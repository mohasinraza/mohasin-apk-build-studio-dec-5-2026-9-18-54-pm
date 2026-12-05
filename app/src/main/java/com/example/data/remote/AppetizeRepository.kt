package com.example.data.remote

import com.example.data.local.SecureCredentialStore
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class AppetizeUploadResponse(
    val publicKey: String = "",
    val appURL: String? = null,
    val manageURL: String? = null,
    val platform: String? = null,
    val message: String? = null
)

class AppetizeRepository(private val credentialStore: SecureCredentialStore) {

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(AppetizeUploadResponse::class.java)

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    suspend fun uploadApkForPreview(apkFile: File): Result<AppetizeUploadResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = credentialStore.getAppetizeToken()
                require(token.isNotBlank()) { "Appetize API token is not configured in Settings." }
                require(apkFile.exists() && apkFile.isFile) { "APK file does not exist." }
                require(apkFile.extension.equals("apk", ignoreCase = true)) {
                    "Appetize Live Preview requires an .apk file (selected: ${apkFile.name})."
                }

                val body = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(
                        "file",
                        apkFile.name,
                        apkFile.asRequestBody("application/vnd.android.package-archive".toMediaTypeOrNull())
                    )
                    .addFormDataPart("platform", "android")
                    .build()

                val request = Request.Builder()
                    .url("https://api.appetize.io/v1/apps")
                    .header("Authorization", Credentials.basic(token, ""))
                    .post(body)
                    .build()

                client.newCall(request).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val msg = when (resp.code) {
                            401 -> "Appetize token is invalid or unauthorized (HTTP 401)."
                            413 -> "APK file is too large for your Appetize plan (HTTP 413)."
                            429 -> "Appetize rate limit reached (HTTP 429). Retry shortly."
                            else -> "Appetize upload failed (HTTP ${resp.code}): ${raw.take(240)}"
                        }
                        throw IllegalStateException(msg)
                    }
                    val parsed = adapter.fromJson(raw)
                        ?: throw IllegalStateException("Unexpected response from Appetize API.")
                    if (parsed.publicKey.isBlank()) {
                        throw IllegalStateException(parsed.message ?: "Appetize returned empty publicKey.")
                    }
                    parsed
                }
            }
        }

    fun buildEmbedUrl(publicKey: String): String =
        "https://appetize.io/embed/$publicKey?device=pixel7&osVersion=14.0&scale=75"
}
