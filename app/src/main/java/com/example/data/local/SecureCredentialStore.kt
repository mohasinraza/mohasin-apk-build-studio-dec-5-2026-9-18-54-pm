package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AiEngine
import com.example.domain.model.BuildType
import com.example.domain.model.StudioPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.studioDataStore by preferencesDataStore(name = "mohasin_studio_secure_prefs")

class SecureCredentialStore(private val context: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "mohasin_studio_aes_master_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private val KEY_GITHUB_TOKEN = stringPreferencesKey("enc_github_token")
        private val KEY_GITHUB_USERNAME = stringPreferencesKey("github_username")
        private val KEY_GEMINI_API = stringPreferencesKey("enc_gemini_api_key")
        private val KEY_GROQ_API = stringPreferencesKey("enc_groq_api_key")
        private val KEY_APPETIZE_TOKEN = stringPreferencesKey("enc_appetize_token")

        private val KEY_DEFAULT_ENGINE = stringPreferencesKey("default_ai_engine")
        private val KEY_AUTO_REPAIR = booleanPreferencesKey("auto_repair_enabled")
        private val KEY_MAX_RETRIES = intPreferencesKey("max_retry_limit")
        private val KEY_DEFAULT_BUILD_TYPE = stringPreferencesKey("default_build_type")
        private val KEY_PRIVATE_REPOS = booleanPreferencesKey("private_repos_default")
        private val KEY_ACTIVE_PROJECT_ID = stringPreferencesKey("active_project_id")

        private val KEY_KEYSTORE_PATH = stringPreferencesKey("signing_keystore_path")
        private val KEY_KEYSTORE_NAME = stringPreferencesKey("signing_keystore_name")
        private val KEY_KEYSTORE_ALIAS = stringPreferencesKey("signing_keystore_alias")
        private val KEY_KEYSTORE_PASS = stringPreferencesKey("enc_signing_keystore_pass")
        private val KEY_KEY_PASS = stringPreferencesKey("enc_signing_key_pass")
    }

    val preferencesFlow: Flow<StudioPreferences> = context.studioDataStore.data.map { prefs ->
        StudioPreferences(
            githubUsername = prefs[KEY_GITHUB_USERNAME].orEmpty(),
            hasGithubToken = !prefs[KEY_GITHUB_TOKEN].isNullOrBlank(),
            hasGeminiKey = !prefs[KEY_GEMINI_API].isNullOrBlank(),
            hasGroqKey = !prefs[KEY_GROQ_API].isNullOrBlank(),
            hasAppetizeToken = !prefs[KEY_APPETIZE_TOKEN].isNullOrBlank(),
            defaultAiEngine = prefs[KEY_DEFAULT_ENGINE]?.let {
                runCatching { AiEngine.valueOf(it) }.getOrNull()
            } ?: AiEngine.GEMINI,
            autoRepairEnabled = prefs[KEY_AUTO_REPAIR] ?: true,
            maxRetryLimit = (prefs[KEY_MAX_RETRIES] ?: 3).coerceIn(1, 8),
            defaultBuildType = prefs[KEY_DEFAULT_BUILD_TYPE]?.let {
                runCatching { BuildType.valueOf(it) }.getOrNull()
            } ?: BuildType.DEBUG_APK,
            privateReposByDefault = prefs[KEY_PRIVATE_REPOS] ?: true,
            keystoreFileName = prefs[KEY_KEYSTORE_NAME].orEmpty(),
            keystoreAlias = prefs[KEY_KEYSTORE_ALIAS].orEmpty(),
            hasKeystorePassword = !prefs[KEY_KEYSTORE_PASS].isNullOrBlank(),
            hasKeyPassword = !prefs[KEY_KEY_PASS].isNullOrBlank()
        )
    }

    val activeProjectIdFlow: Flow<Long?> = context.studioDataStore.data.map { prefs ->
        prefs[KEY_ACTIVE_PROJECT_ID]?.toLongOrNull()
    }

    suspend fun setActiveProjectId(projectId: Long?) {
        context.studioDataStore.edit { prefs ->
            if (projectId == null) prefs.remove(KEY_ACTIVE_PROJECT_ID)
            else prefs[KEY_ACTIVE_PROJECT_ID] = projectId.toString()
        }
    }

    suspend fun saveGithubCredentials(token: String, username: String) {
        val trimmed = token.trim()
        context.studioDataStore.edit { prefs ->
            if (trimmed.isNotEmpty()) {
                prefs[KEY_GITHUB_TOKEN] = encrypt(trimmed)
            }
            prefs[KEY_GITHUB_USERNAME] = username.trim()
        }
    }

    suspend fun clearGithubCredentials() {
        context.studioDataStore.edit { prefs ->
            prefs.remove(KEY_GITHUB_TOKEN)
            prefs.remove(KEY_GITHUB_USERNAME)
        }
    }

    suspend fun getGithubToken(): String = getDecrypted(KEY_GITHUB_TOKEN)

    suspend fun saveGeminiKey(key: String) {
        saveEncryptedOrRemove(KEY_GEMINI_API, key)
    }

    suspend fun getGeminiKey(): String = getDecrypted(KEY_GEMINI_API)

    suspend fun saveGroqKey(key: String) {
        saveEncryptedOrRemove(KEY_GROQ_API, key)
    }

    suspend fun getGroqKey(): String = getDecrypted(KEY_GROQ_API)

    suspend fun saveAppetizeToken(token: String) {
        saveEncryptedOrRemove(KEY_APPETIZE_TOKEN, token)
    }

    suspend fun getAppetizeToken(): String = getDecrypted(KEY_APPETIZE_TOKEN)

    suspend fun savePreferences(
        defaultAiEngine: AiEngine,
        autoRepairEnabled: Boolean,
        maxRetryLimit: Int,
        defaultBuildType: BuildType,
        privateReposByDefault: Boolean
    ) {
        context.studioDataStore.edit { prefs ->
            prefs[KEY_DEFAULT_ENGINE] = defaultAiEngine.name
            prefs[KEY_AUTO_REPAIR] = autoRepairEnabled
            prefs[KEY_MAX_RETRIES] = maxRetryLimit.coerceIn(1, 8)
            prefs[KEY_DEFAULT_BUILD_TYPE] = defaultBuildType.name
            prefs[KEY_PRIVATE_REPOS] = privateReposByDefault
        }
    }

    suspend fun saveSigningConfig(
        keystoreFile: File?,
        keystoreDisplayName: String,
        alias: String,
        storePassword: String,
        keyPassword: String
    ) {
        context.studioDataStore.edit { prefs ->
            if (keystoreFile != null && keystoreFile.exists()) {
                prefs[KEY_KEYSTORE_PATH] = keystoreFile.absolutePath
                prefs[KEY_KEYSTORE_NAME] = keystoreDisplayName
            }
            prefs[KEY_KEYSTORE_ALIAS] = alias.trim()
            if (storePassword.isNotEmpty()) {
                prefs[KEY_KEYSTORE_PASS] = encrypt(storePassword)
            }
            if (keyPassword.isNotEmpty()) {
                prefs[KEY_KEY_PASS] = encrypt(keyPassword)
            }
        }
    }

    suspend fun clearSigningConfig() {
        val currentPath = context.studioDataStore.data.first()[KEY_KEYSTORE_PATH]
        if (!currentPath.isNullOrBlank()) {
            runCatching { File(currentPath).delete() }
        }
        context.studioDataStore.edit { prefs ->
            prefs.remove(KEY_KEYSTORE_PATH)
            prefs.remove(KEY_KEYSTORE_NAME)
            prefs.remove(KEY_KEYSTORE_ALIAS)
            prefs.remove(KEY_KEYSTORE_PASS)
            prefs.remove(KEY_KEY_PASS)
        }
    }

    suspend fun getKeystoreFile(): File? {
        val path = context.studioDataStore.data.first()[KEY_KEYSTORE_PATH] ?: return null
        val file = File(path)
        return if (file.exists()) file else null
    }

    suspend fun getKeystoreAlias(): String =
        context.studioDataStore.data.first()[KEY_KEYSTORE_ALIAS].orEmpty()

    suspend fun getKeystorePassword(): String = getDecrypted(KEY_KEYSTORE_PASS)

    suspend fun getKeyPassword(): String = getDecrypted(KEY_KEY_PASS)

    suspend fun clearAllSecrets() {
        clearGithubCredentials()
        clearSigningConfig()
        context.studioDataStore.edit { prefs ->
            prefs.remove(KEY_GEMINI_API)
            prefs.remove(KEY_GROQ_API)
            prefs.remove(KEY_APPETIZE_TOKEN)
        }
    }

    private suspend fun saveEncryptedOrRemove(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        rawValue: String
    ) {
        val trimmed = rawValue.trim()
        context.studioDataStore.edit { prefs ->
            if (trimmed.isEmpty()) prefs.remove(key)
            else prefs[key] = encrypt(trimmed)
        }
    }

    private suspend fun getDecrypted(
        key: androidx.datastore.preferences.core.Preferences.Key<String>
    ): String {
        val encoded = context.studioDataStore.data.first()[key] ?: return ""
        return decrypt(encoded)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) return ""
            val ivLength = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLength) return ""
            val iv = combined.copyOfRange(1, 1 + ivLength)
            val cipherBytes = combined.copyOfRange(1 + ivLength, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrElse { "" }
    }
}
