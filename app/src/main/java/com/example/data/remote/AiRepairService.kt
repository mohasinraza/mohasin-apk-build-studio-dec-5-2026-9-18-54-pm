package com.example.data.remote

import com.example.data.local.SecureCredentialStore
import com.example.data.project.ProjectFileManager
import com.example.domain.model.AiEngine
import com.example.domain.model.AiFilePatch
import com.example.domain.model.AiRepairProposal
import com.example.domain.model.ErrorDiagnosis
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class AiPatchPayload(
    @Json(name = "errorCategory") val errorCategory: String = "Gradle build errors",
    @Json(name = "rootCause") val rootCause: String = "",
    @Json(name = "explanation") val explanation: String = "",
    @Json(name = "patches") val patches: List<AiPatchItem> = emptyList()
)

@JsonClass(generateAdapter = true)
data class AiPatchItem(
    val path: String,
    val content: String,
    val reason: String = ""
)

object BuildErrorDiagnoser {

    fun diagnose(rawLogs: String, projectDir: File): ErrorDiagnosis {
        val lower = rawLogs.lowercase()
        val category = when {
            "inconsistent jvm-target" in lower || "jvmtarget" in lower || "org.gradle.java.home" in lower ||
                ("java" in lower && "release" in lower && "version" in lower) || "unsupported class file major version" in lower -> "JDK & JVM target errors"
            "signingconfig" in lower || "keystore" in lower || "storefile" in lower || "keyalias" in lower -> "Signing & keystore errors"
            "duplicate class" in lower || "duplicate entry" in lower -> "Duplicate classes"
            "manifest merger failed" in lower || "androidmanifest.xml" in lower -> "AndroidManifest.xml errors"
            "namespace not specified" in lower || "namespace" in lower && "build.gradle" in lower -> "Namespace errors"
            "uses-sdk:minsdkversion" in lower || "minsdkversion" in lower -> "Minimum SDK conflicts"
            "compilesdk" in lower || "requires android gradle plugin" in lower || "targetsdk" in lower -> "SDK version conflicts"
            "could not find" in lower || "failed to resolve" in lower || "unresolved dependency" in lower -> "Missing libraries"
            "conflict" in lower && "version" in lower -> "Gradle dependency conflicts"
            "aapt" in lower || "resource" in lower && ".xml" in lower -> "XML resource errors"
            "unresolved reference" in lower && "import" in lower -> "Invalid imports"
            "e: file://" in lower || ".kt:" in lower -> "Kotlin compilation errors"
            ".java:" in lower && "error:" in lower -> "Java compilation errors"
            "no such file" in lower || "file not found" in lower -> "Missing files"
            "gradle.properties" in lower || "settings.gradle" in lower -> "Build configuration errors"
            else -> "Gradle build errors"
        }

        val lines = rawLogs.lines()
        val keyLines = lines.filter { line ->
            val l = line.lowercase()
            "error:" in l ||
                "e: " in l ||
                "failure:" in l ||
                "execution failed" in l ||
                "could not " in l ||
                "duplicate class" in l ||
                "manifest merger" in l ||
                "aapt" in l ||
                "exception" in l ||
                "what went wrong:" in l
        }.take(45).ifEmpty { lines.takeLast(35) }

        // Locate suspected relative paths inside projectDir
        val suspected = linkedSetOf<String>()
        val pathRegex = Regex("""([A-Za-z0-9_./-]+\.(?:kt|java|xml|gradle|kts|properties|toml))""")
        pathRegex.findAll(rawLogs).forEach { match ->
            val rawPath = match.groupValues[1].replace('\\', '/')
            // Match suffix against actual project files
            projectDir.walkTopDown()
                .filter { it.isFile && !it.absolutePath.contains("/.git/") }
                .firstOrNull { file ->
                    val rel = file.relativeTo(projectDir).path.replace('\\', '/')
                    rawPath.endsWith(rel) || rel.endsWith(rawPath.substringAfterLast('/'))
                }?.let { matched ->
                    suspected.add(matched.relativeTo(projectDir).path.replace('\\', '/'))
                }
        }

        val summary = keyLines.firstOrNull { it.isNotBlank() }?.trim()?.take(220)
            ?: "Build failed during remote Gradle execution."

        return ErrorDiagnosis(
            category = category,
            summary = summary,
            keyLogLines = keyLines,
            suspectedFiles = suspected.take(8)
        )
    }
}

class AiRepairService(private val credentialStore: SecureCredentialStore) {

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val patchAdapter = moshi.adapter(AiPatchPayload::class.java)

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun generateRepairProposal(
        engine: AiEngine,
        projectDir: File,
        rawErrorLogs: String,
        diagnosis: ErrorDiagnosis
    ): Result<AiRepairProposal> = withContext(Dispatchers.IO) {
        runCatching {
            val filesMap = ProjectFileManager.collectKeyProjectFilesForAi(projectDir, diagnosis.suspectedFiles)
            val prompt = buildRepairPrompt(rawErrorLogs, diagnosis, filesMap)

            val rawJson = when (engine) {
                AiEngine.GEMINI -> {
                    val key = credentialStore.getGeminiKey()
                    require(key.isNotBlank()) { "Google Gemini API key is not configured in Settings." }
                    callGemini(key, prompt)
                }
                AiEngine.GROQ -> {
                    val key = credentialStore.getGroqKey()
                    require(key.isNotBlank()) { "Groq API key is not configured in Settings." }
                    callGroq(key, prompt)
                }
            }

            val cleanedJson = extractJsonObject(rawJson)
            val payload = patchAdapter.fromJson(cleanedJson)
                ?: throw IllegalStateException("AI returned invalid JSON repair response.")

            val safePatches = payload.patches.mapNotNull { item ->
                val cleanPath = item.path.trim().trimStart('/')
                if (cleanPath.isBlank() || cleanPath.contains("..")) null
                else AiFilePatch(path = cleanPath, content = item.content, reason = item.reason)
            }

            require(safePatches.isNotEmpty()) {
                "AI analyzed the error (${payload.rootCause.ifBlank { diagnosis.category }}) but returned no file patches."
            }

            AiRepairProposal(
                engine = engine,
                rootCause = payload.rootCause.ifBlank { diagnosis.summary },
                errorCategory = payload.errorCategory.ifBlank { diagnosis.category },
                explanation = payload.explanation.ifBlank { "Applied targeted build repair." },
                patches = safePatches
            )
        }
    }

    private fun buildRepairPrompt(
        rawLogs: String,
        diagnosis: ErrorDiagnosis,
        files: Map<String, String>
    ): String {
        val trimmedLogs = if (rawLogs.length > 18_000) rawLogs.takeLast(18_000) else rawLogs
        val filesSection = buildString {
            files.forEach { (path, content) ->
                appendLine("--- FILE: $path ---")
                appendLine(content)
                appendLine()
            }
        }
        return """
You are an expert Android Gradle, Kotlin, Java, and AndroidManifest build engineer.
Diagnose the exact root cause of the Android cloud build failure and produce minimal, targeted file patches that fix the build WITHOUT removing working features or making unrelated code edits.

Important cloud environment rules:
- Remote builds run on Linux Ubuntu with JDK 17/21 and Android SDK already installed. Never add local Windows/Mac paths or org.gradle.java.home in gradle.properties.
- Align Java compileOptions (sourceCompatibility/targetCompatibility) and Kotlin jvmTarget (e.g., JavaVersion.VERSION_17 and jvmTarget = "17") if there is any JVM mismatch.
- For Release builds, signing credentials are injected by Gradle CLI (-Pandroid.injected.signing.*). If build.gradle(.kts) references a missing local storeFile path (like C:\... or missing .jks), remove the broken hardcoded signingConfigs/signingConfig reference in release buildType so injected signing succeeds cleanly.
- If AGP 8+ complains about missing namespace, add `namespace = "..."` inside `android { }` and remove `package="..."` from AndroidManifest.xml if needed.

Detected Error Category: ${diagnosis.category}
Key Log Lines:
${diagnosis.keyLogLines.joinToString("\n")}

Full Relevant Build Logs:
$trimmedLogs

Project Files:
$filesSection

Return ONLY valid JSON matching this exact schema:
{
  "errorCategory": "string",
  "rootCause": "concise root cause explanation",
  "explanation": "clear explanation of what each changed file fixes",
  "patches": [
    {
      "path": "relative/path/from/project/root",
      "reason": "why this file is updated",
      "content": "COMPLETE updated file content (never truncate)"
    }
  ]
}
        """.trimIndent()
    }

    private fun callGemini(apiKey: String, prompt: String): String {
        val bodyMap = mapOf(
            "contents" to listOf(
                mapOf(
                    "parts" to listOf(mapOf("text" to prompt))
                )
            ),
            "generationConfig" to mapOf(
                "temperature" to 0.15,
                "responseMimeType" to "application/json"
            )
        )
        val jsonBody = moshi.adapter<Map<String, Any>>(Map::class.java).toJson(bodyMap)
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent")
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Gemini API error (${resp.code}): ${raw.take(260)}")
            }
            val parsed = moshi.adapter<Map<String, Any>>(Map::class.java).fromJson(raw)
            val candidates = parsed?.get("candidates") as? List<*>
            val first = candidates?.firstOrNull() as? Map<*, *>
            val content = first?.get("content") as? Map<*, *>
            val parts = content?.get("parts") as? List<*>
            val text = (parts?.firstOrNull() as? Map<*, *>)?.get("text") as? String
            return text ?: throw IllegalStateException("Gemini API returned empty content.")
        }
    }

    private fun callGroq(apiKey: String, prompt: String): String {
        val bodyMap = mapOf(
            "model" to "llama-3.3-70b-versatile",
            "temperature" to 0.15,
            "response_format" to mapOf("type" to "json_object"),
            "messages" to listOf(
                mapOf(
                    "role" to "system",
                    "content" to "You are an Android build error repair engine. Output strictly valid JSON with complete updated file contents."
                ),
                mapOf(
                    "role" to "user",
                    "content" to prompt
                )
            )
        )
        val jsonBody = moshi.adapter<Map<String, Any>>(Map::class.java).toJson(bodyMap)
        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Groq API error (${resp.code}): ${raw.take(260)}")
            }
            val parsed = moshi.adapter<Map<String, Any>>(Map::class.java).fromJson(raw)
            val choices = parsed?.get("choices") as? List<*>
            val first = choices?.firstOrNull() as? Map<*, *>
            val message = first?.get("message") as? Map<*, *>
            val text = message?.get("content") as? String
            return text ?: throw IllegalStateException("Groq API returned empty completion.")
        }
    }

    private fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed
        val fenced = Regex("""```(?:json)?\s*(\{[\s\S]*\})\s*```""").find(trimmed)?.groupValues?.getOrNull(1)
        if (!fenced.isNullOrBlank()) return fenced.trim()
        val firstBrace = trimmed.indexOf('{')
        val lastBrace = trimmed.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return trimmed.substring(firstBrace, lastBrace + 1)
        }
        return trimmed
    }
}
