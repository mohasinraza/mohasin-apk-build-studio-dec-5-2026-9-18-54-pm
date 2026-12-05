package com.example.data.remote

import android.content.Context
import android.util.Base64
import com.example.data.local.SecureCredentialStore
import com.example.domain.model.BuildType
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class GitHubRepository(
    private val context: Context,
    private val credentialStore: SecureCredentialStore
) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private fun createApi(token: String): GitHubApiService {
        val authInterceptor = Interceptor { chain ->
            val request = chain.request().newBuilder()
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .apply {
                    if (token.isNotBlank()) {
                        header("Authorization", "Bearer $token")
                    }
                }
                .build()
            chain.proceed(request)
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        return Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GitHubApiService::class.java)
    }

    suspend fun verifyConnection(token: String): Result<GitHubUserDto> = withContext(Dispatchers.IO) {
        runCatching {
            val api = createApi(token.trim())
            val resp = api.getCurrentUser()
            unwrap(resp, "Verify GitHub account")
        }
    }

    suspend fun ensurePrivateRepo(
        preferredName: String,
        isPrivate: Boolean = true
    ): Result<GitHubRepoDto> = withContext(Dispatchers.IO) {
        runCatching {
            val token = credentialStore.getGithubToken()
            require(token.isNotBlank()) { "GitHub token is not configured in Settings." }
            val api = createApi(token)
            val user = unwrap(api.getCurrentUser(), "Fetch GitHub user")
            val sanitized = preferredName.lowercase()
                .replace(Regex("[^a-z0-9._-]"), "-")
                .replace(Regex("-+"), "-")
                .trim('-')
                .ifBlank { "android-studio-project" }

            val existing = api.getRepo(user.login, sanitized)
            if (existing.isSuccessful && existing.body() != null) {
                return@runCatching existing.body()!!
            }

            val created = api.createRepo(
                CreateRepoRequest(
                    name = sanitized,
                    description = "Managed by Mohasin APK Build Studio",
                    private = isPrivate,
                    autoInit = true
                )
            )
            unwrap(created, "Create GitHub repository")
        }
    }

    suspend fun syncSigningSecrets(
        owner: String,
        repo: String,
        keystoreFile: File,
        storePassword: String,
        alias: String,
        keyPassword: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val token = credentialStore.getGithubToken()
            require(token.isNotBlank()) { "GitHub token is missing." }
            val api = createApi(token)
            val publicKey = unwrap(
                api.getActionsPublicKey(owner, repo),
                "Fetch GitHub Actions public key"
            )

            val keystoreB64 = Base64.encodeToString(keystoreFile.readBytes(), Base64.NO_WRAP)
            val secrets = mapOf(
                "SIGNING_KEYSTORE_BASE64" to keystoreB64,
                "SIGNING_STORE_PASSWORD" to storePassword,
                "SIGNING_KEY_ALIAS" to alias,
                "SIGNING_KEY_PASSWORD" to keyPassword
            )

            for ((name, value) in secrets) {
                val encrypted = GitHubSecretEncryptor.sealForGitHub(value, publicKey.key)
                val resp = api.upsertActionsSecret(
                    owner = owner,
                    repo = repo,
                    secretName = name,
                    body = UpsertSecretRequest(encryptedValue = encrypted, keyId = publicKey.keyId)
                )
                if (!resp.isSuccessful) {
                    throw IllegalStateException(formatHttpError(resp, "Upload secret $name"))
                }
            }
        }
    }

    suspend fun pushProjectAndWorkflow(
        owner: String,
        repo: String,
        branch: String,
        projectDir: File,
        commitMessage: String,
        defaultJavaVersion: String = "17",
        onlyRelativePaths: Set<String>? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val token = credentialStore.getGithubToken()
            require(token.isNotBlank()) { "GitHub token is missing." }
            val api = createApi(token)

            val refResp = unwrap(api.getBranchRef(owner, repo, branch), "Read branch HEAD")
            val headSha = refResp.obj.sha
            val headCommit = unwrap(api.getCommit(owner, repo, headSha), "Read base commit")
            val baseTreeSha = headCommit.tree.sha

            val filesToUpload = mutableListOf<Pair<String, ByteArray>>()
            if (onlyRelativePaths == null) {
                projectDir.walkTopDown()
                    .filter {
                        it.isFile &&
                            !it.absolutePath.contains("/.git/") &&
                            !it.absolutePath.contains("/.gradle/") &&
                            !it.absolutePath.contains("/.idea/") &&
                            !it.absolutePath.contains("/.cxx/") &&
                            !it.absolutePath.contains("/build/") &&
                            !it.name.equals("local.properties", ignoreCase = true) &&
                            !it.name.endsWith(".iml", ignoreCase = true) &&
                            !it.name.endsWith(".jks", ignoreCase = true) &&
                            !it.name.endsWith(".keystore", ignoreCase = true) &&
                            !it.name.endsWith(".p12", ignoreCase = true) &&
                            !it.name.endsWith(".pfx", ignoreCase = true) &&
                            it.length() <= 10_000_000L
                    }
                    .forEach { file ->
                        val rel = file.relativeTo(projectDir).path.replace('\\', '/')
                        filesToUpload += rel to file.readBytes()
                    }
                val workflowBytes = GitHubWorkflowTemplates
                    .generateAndroidBuildWorkflow(defaultJavaVersion)
                    .toByteArray(Charsets.UTF_8)
                filesToUpload.removeAll { it.first == GitHubWorkflowTemplates.WORKFLOW_PATH }
                filesToUpload += GitHubWorkflowTemplates.WORKFLOW_PATH to workflowBytes
            } else {
                onlyRelativePaths.forEach { rel ->
                    val target = File(projectDir, rel)
                    if (target.exists() && target.isFile) {
                        filesToUpload += rel.replace('\\', '/') to target.readBytes()
                    }
                }
            }

            require(filesToUpload.isNotEmpty()) { "No project files to upload." }

            // Upload blobs in bounded batches of 6 for reliability & speed
            val treeEntries = mutableListOf<GitTreeEntryRequest>()
            coroutineScope {
                filesToUpload.chunked(6).forEach { batch ->
                    val entries = batch.map { (path, bytes) ->
                        async {
                            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                            val blob = unwrap(
                                api.createBlob(
                                    owner,
                                    repo,
                                    CreateBlobRequest(content = b64, encoding = "base64")
                                ),
                                "Upload file $path"
                            )
                            val mode = if (path == "gradlew" || path.endsWith(".sh")) "100755" else "100644"
                            GitTreeEntryRequest(
                                path = path,
                                mode = mode,
                                type = "blob",
                                sha = blob.sha
                            )
                        }
                    }.awaitAll()
                    treeEntries += entries
                }
            }

            val tree = unwrap(
                api.createTree(
                    owner,
                    repo,
                    CreateTreeRequest(baseTree = baseTreeSha, tree = treeEntries)
                ),
                "Create Git tree"
            )
            val commit = unwrap(
                api.createCommit(
                    owner,
                    repo,
                    CreateCommitRequest(
                        message = commitMessage,
                        tree = tree.sha,
                        parents = listOf(headSha)
                    )
                ),
                "Create commit"
            )
            unwrap(
                api.updateBranchRef(owner, repo, branch, UpdateRefRequest(sha = commit.sha)),
                "Update branch ref"
            )
            commit.sha
        }
    }

    suspend fun triggerBuildWorkflow(
        owner: String,
        repo: String,
        branch: String,
        buildType: BuildType,
        javaVersion: String = "17"
    ): Result<WorkflowRunDto> = withContext(Dispatchers.IO) {
        runCatching {
            val token = credentialStore.getGithubToken()
            require(token.isNotBlank()) { "GitHub token is missing." }
            val api = createApi(token)

            val beforeIds = api.listWorkflowRuns(owner, repo, perPage = 5)
                .body()?.workflowRuns?.map { it.id }?.toSet() ?: emptySet()

            // Retry briefly if GitHub is still indexing a newly pushed workflow file (404)
            var dispatched = false
            var lastError = ""
            for (attempt in 0..4) {
                val dispatchResp = api.dispatchWorkflow(
                    owner = owner,
                    repo = repo,
                    workflowId = GitHubWorkflowTemplates.WORKFLOW_FILENAME,
                    body = WorkflowDispatchRequest(
                        ref = branch,
                        inputs = mapOf(
                            "build_type" to buildType.workflowInput,
                            "java_version" to javaVersion
                        )
                    )
                )
                if (dispatchResp.isSuccessful) {
                    dispatched = true
                    break
                }
                lastError = formatHttpError(dispatchResp, "Trigger GitHub Actions build")
                if (dispatchResp.code() == 404 && attempt < 4) {
                    delay(2500L)
                } else {
                    break
                }
            }
            if (!dispatched) {
                throw IllegalStateException(lastError)
            }

            repeat(12) {
                delay(2500L)
                val runs = unwrap(api.listWorkflowRuns(owner, repo, perPage = 10), "Poll workflow runs")
                val newlyCreated = runs.workflowRuns.firstOrNull { it.id !in beforeIds }
                if (newlyCreated != null) return@runCatching newlyCreated
            }

            val fallback = unwrap(api.listWorkflowRuns(owner, repo, perPage = 5), "Fetch latest workflow run")
            fallback.workflowRuns.firstOrNull()
                ?: throw IllegalStateException("Workflow dispatched, but no run appeared yet on GitHub Actions.")
        }
    }

    suspend fun getWorkflowRun(owner: String, repo: String, runId: Long): Result<WorkflowRunDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val api = createApi(credentialStore.getGithubToken())
                unwrap(api.getWorkflowRun(owner, repo, runId), "Check build status")
            }
        }

    suspend fun fetchRunFailureLogs(owner: String, repo: String, runId: Long): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val api = createApi(credentialStore.getGithubToken())
                val jobsResp = unwrap(api.listRunJobs(owner, repo, runId), "Fetch build jobs")
                val failingJobs = jobsResp.jobs.filter {
                    it.conclusion == "failure" || it.conclusion == "timed_out"
                }.ifEmpty { jobsResp.jobs }

                val sb = StringBuilder()
                for (job in failingJobs) {
                    sb.appendLine("=== JOB: ${job.name} (${job.conclusion ?: job.status}) ===")
                    val failedSteps = job.steps.filter { it.conclusion == "failure" }
                    if (failedSteps.isNotEmpty()) {
                        sb.appendLine("Failed steps: ${failedSteps.joinToString { it.name }}")
                    }
                    val logResp = api.downloadJobLogs(owner, repo, job.id)
                    if (logResp.isSuccessful) {
                        val rawLog = logResp.body()?.string().orEmpty()
                        sb.appendLine(if (rawLog.length > 80_000) rawLog.takeLast(80_000) else rawLog)
                    } else {
                        sb.appendLine("(Log download returned HTTP ${logResp.code()})")
                    }
                }
                sb.toString().ifBlank { "No job logs returned by GitHub Actions." }
            }
        }

    suspend fun listArtifacts(owner: String, repo: String, runId: Long): Result<List<ArtifactDto>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val api = createApi(credentialStore.getGithubToken())
                unwrap(api.listRunArtifacts(owner, repo, runId), "List build artifacts").artifacts
            }
        }

    suspend fun downloadAndExtractArtifact(
        owner: String,
        repo: String,
        artifact: ArtifactDto,
        projectName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val api = createApi(credentialStore.getGithubToken())
            val resp = api.downloadArtifactZip(owner, repo, artifact.id)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException(formatHttpError(resp, "Download artifact"))
            }

            val buildsDir = File(context.filesDir, "builds").apply { mkdirs() }
            val safePrefix = projectName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(24)
            var extractedTarget: File? = null

            resp.body()!!.byteStream().use { raw ->
                ZipInputStream(BufferedInputStream(raw)).use { zip ->
                    val canonicalRoot = buildsDir.canonicalPath + File.separator
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val fileName = "${safePrefix}_${artifact.id}_${File(entry.name).name}"
                            val outFile = File(buildsDir, fileName)
                            if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                                throw SecurityException("Unsafe artifact path: ${entry.name}")
                            }
                            FileOutputStream(outFile).use { fos -> zip.copyTo(fos) }
                            if (outFile.extension.lowercase() in setOf("apk", "aab")) {
                                extractedTarget = outFile
                            } else if (extractedTarget == null) {
                                extractedTarget = outFile
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }
            extractedTarget ?: throw IllegalStateException("Artifact archive contained no APK/AAB files.")
        }
    }

    private fun <T> unwrap(response: Response<T>, action: String): T {
        if (response.isSuccessful && response.body() != null) {
            return response.body()!!
        }
        throw IllegalStateException(formatHttpError(response, action))
    }

    private fun formatHttpError(response: Response<*>, action: String): String {
        val code = response.code()
        val remaining = response.headers()["X-RateLimit-Remaining"]
        val errBody = runCatching { response.errorBody()?.string()?.take(240) }.getOrNull().orEmpty()
        return when {
            code == 401 -> "$action failed (401 Unauthorized): GitHub token is invalid or expired."
            code == 403 && remaining == "0" -> "$action failed (403 Rate Limited): GitHub API rate limit exceeded. Try again shortly."
            code == 429 -> "$action failed (429 Too Many Requests): GitHub rate limit triggered."
            code == 404 -> "$action failed (404 Not Found): Repository, branch, or workflow was not found."
            else -> "$action failed (HTTP $code): ${errBody.ifBlank { response.message() }}"
        }
    }
}
