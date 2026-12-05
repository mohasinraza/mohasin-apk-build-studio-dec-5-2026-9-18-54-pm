package com.example.ui.state

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.BuildHistoryEntity
import com.example.data.local.ImportedProjectEntity
import com.example.data.local.RepairHistoryEntity
import com.example.data.local.SecureCredentialStore
import com.example.data.local.StudioDatabase
import com.example.data.project.ApkInspector
import com.example.data.project.BuildReadinessChecker
import com.example.data.project.KeystoreManager
import com.example.data.project.ProjectAnalyzer
import com.example.data.project.ProjectFileManager
import com.example.data.project.ProjectImportManager
import com.example.data.remote.AppetizeRepository
import com.example.data.remote.GitHubRepository
import com.example.domain.model.AiEngine
import com.example.domain.model.ApkInspectionInfo
import com.example.domain.model.BuildType
import com.example.domain.model.CodeSearchResult
import com.example.domain.model.FileBrowserEntry
import com.example.domain.model.FileChangeDiff
import com.example.domain.model.ImportType
import com.example.domain.model.LivePreviewSession
import com.example.domain.model.ReadinessCheckItem
import com.example.domain.model.StudioPreferences
import com.example.worker.ActiveBuildSession
import com.example.worker.BuildRepairCoordinatorHolder
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore

data class FileBrowserUiState(
    val currentDir: String = "",
    val entries: List<FileBrowserEntry> = emptyList(),
    val modifiedFiles: List<String> = emptyList(),
    val searchQuery: String = "",
    val isCodeSearchMode: Boolean = false,
    val fileSearchResults: List<FileBrowserEntry> = emptyList(),
    val codeSearchResults: List<CodeSearchResult> = emptyList(),
    val openFilePath: String? = null,
    val openFileContent: String = "",
    val originalFileContent: String = "",
    val isDirty: Boolean = false
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val db = StudioDatabase.getInstance(application)
    private val credentialStore = SecureCredentialStore(application)
    private val importManager = ProjectImportManager(application)
    private val githubRepository = GitHubRepository(application, credentialStore)
    private val appetizeRepository = AppetizeRepository(credentialStore)
    private val coordinator = BuildRepairCoordinatorHolder.get(application)

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val stringListAdapter = moshi.adapter<List<String>>(
        Types.newParameterizedType(List::class.java, String::class.java)
    )
    private val diffListAdapter = moshi.adapter<List<FileChangeDiff>>(
        Types.newParameterizedType(List::class.java, FileChangeDiff::class.java)
    )

    val preferences: StateFlow<StudioPreferences> = credentialStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudioPreferences())

    val allProjects: StateFlow<List<ImportedProjectEntity>> = db.projectDao().observeAllProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeProject: StateFlow<ImportedProjectEntity?> = combine(
        allProjects,
        credentialStore.activeProjectIdFlow
    ) { list, activeId ->
        list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val buildHistory: StateFlow<List<BuildHistoryEntity>> = db.buildHistoryDao().observeAllBuilds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val repairHistory: StateFlow<List<RepairHistoryEntity>> = db.repairHistoryDao().observeAllRepairs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val buildSession: StateFlow<ActiveBuildSession> = coordinator.session

    private val _selectedBuildType = MutableStateFlow(BuildType.DEBUG_APK)
    val selectedBuildType: StateFlow<BuildType> = _selectedBuildType.asStateFlow()

    private val _selectedJdk = MutableStateFlow("Auto")
    val selectedJdk: StateFlow<String> = _selectedJdk.asStateFlow()

    private val _readinessChecks = MutableStateFlow<List<ReadinessCheckItem>>(emptyList())
    val readinessChecks: StateFlow<List<ReadinessCheckItem>> = _readinessChecks.asStateFlow()

    private val _fileBrowserState = MutableStateFlow(FileBrowserUiState())
    val fileBrowserState: StateFlow<FileBrowserUiState> = _fileBrowserState.asStateFlow()

    private val _livePreview = MutableStateFlow(LivePreviewSession())
    val livePreview: StateFlow<LivePreviewSession> = _livePreview.asStateFlow()

    private val _apkInspection = MutableStateFlow<ApkInspectionInfo?>(null)
    val apkInspection: StateFlow<ApkInspectionInfo?> = _apkInspection.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _isVerifyingGithub = MutableStateFlow(false)
    val isVerifyingGithub: StateFlow<Boolean> = _isVerifyingGithub.asStateFlow()

    init {
        viewModelScope.launch {
            combine(activeProject, _selectedBuildType, preferences) { project, bType, prefs ->
                Triple(project, bType, prefs)
            }.collect { (project, bType, prefs) ->
                if (project != null) {
                    refreshReadiness(project, bType, prefs)
                    loadDirectory(project, _fileBrowserState.value.currentDir)
                    refreshApkInspectionForProject(project)
                } else {
                    _readinessChecks.value = emptyList()
                    _fileBrowserState.value = FileBrowserUiState()
                    _apkInspection.value = null
                }
            }
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun postBanner(message: String) {
        _statusBanner.value = message
    }

    fun selectProject(projectId: Long) {
        viewModelScope.launch {
            credentialStore.setActiveProjectId(projectId)
            _fileBrowserState.value = FileBrowserUiState()
        }
    }

    fun deleteProject(project: ImportedProjectEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { File(project.rootPath).deleteRecursively() }
            runCatching { File(project.backupPath).deleteRecursively() }
            db.projectDao().deleteProjectById(project.id)
            _statusBanner.value = "Removed workspace '${project.name}'"
        }
    }

    fun importProjectUri(uri: Uri) {
        viewModelScope.launch {
            _isImporting.value = true
            val result = importManager.importFromUri(uri)
            result.onSuccess { entity ->
                val insertedId = withContext(Dispatchers.IO) {
                    db.projectDao().insertProject(entity)
                }
                credentialStore.setActiveProjectId(insertedId)
                _fileBrowserState.value = FileBrowserUiState()
                _statusBanner.value = "Imported '${entity.name}' (${entity.fileCount} files, backup created)"
            }.onFailure { err ->
                _statusBanner.value = "Import failed: ${err.message}"
            }
            _isImporting.value = false
        }
    }

    fun setBuildType(buildType: BuildType) {
        _selectedBuildType.value = buildType
    }

    fun setSelectedJdk(jdk: String) {
        _selectedJdk.value = jdk
    }

    fun refreshReadiness(
        project: ImportedProjectEntity? = activeProject.value,
        buildType: BuildType = _selectedBuildType.value,
        prefs: StudioPreferences = preferences.value
    ) {
        if (project == null) return
        viewModelScope.launch(Dispatchers.IO) {
            val dir = File(project.rootPath)
            _readinessChecks.value = BuildReadinessChecker.evaluate(dir, buildType, prefs)
        }
    }

    fun autoFixReadinessCheck(checkId: String) {
        val project = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val fixed = BuildReadinessChecker.autoFixCheck(File(project.rootPath), checkId)
            reanalyzeAndRefreshAfterFix(project)
            _statusBanner.value = if (fixed) "Applied auto-fix for $checkId (backup preserved)"
            else "No automatic changes needed for $checkId"
        }
    }

    fun autoFixAllReadinessChecks() {
        val project = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val count = BuildReadinessChecker.autoFixAllSafeChecks(File(project.rootPath))
            reanalyzeAndRefreshAfterFix(project)
            _statusBanner.value = if (count > 0) "Auto-fixed $count project readiness issue(s)"
            else "All auto-fixable checks are already clean"
        }
    }

    private suspend fun reanalyzeAndRefreshAfterFix(project: ImportedProjectEntity) {
        val summary = ProjectAnalyzer.analyze(
            File(project.rootPath),
            project.name,
            ImportType.valueOf(project.importType)
        )
        val updated = project.copy(
            packageId = summary.packageId,
            hasGradleWrapper = summary.hasGradleWrapper,
            gradleVersion = summary.gradleVersion,
            agpVersion = summary.agpVersion,
            kotlinVersion = summary.kotlinVersion,
            compileSdk = summary.compileSdk,
            minSdk = summary.minSdk,
            targetSdk = summary.targetSdk,
            fileCount = summary.fileCount,
            totalLines = summary.totalLines,
            sizeBytes = summary.totalSizeBytes,
            updatedAt = System.currentTimeMillis()
        )
        db.projectDao().updateProject(updated)
        refreshReadiness(updated)
        loadDirectory(updated, _fileBrowserState.value.currentDir)
    }

    fun startCloudBuild() {
        val project = activeProject.value ?: run {
            _statusBanner.value = "Import an Android project first."
            return
        }
        val prefs = preferences.value
        if (!prefs.hasGithubToken) {
            _statusBanner.value = "Connect your GitHub access token in Settings first."
            return
        }
        val bType = _selectedBuildType.value
        if (bType != BuildType.DEBUG_APK &&
            (prefs.keystoreFileName.isBlank() || !prefs.hasKeystorePassword || !prefs.hasKeyPassword)
        ) {
            _statusBanner.value = "Tap 'Signing' (or Fix) to generate or import a Release Keystore first."
            return
        }
        coordinator.startCloudBuild(
            project = project,
            buildType = bType,
            aiEngine = prefs.defaultAiEngine,
            autoRepair = prefs.autoRepairEnabled,
            maxRetries = prefs.maxRetryLimit,
            preferredJdk = _selectedJdk.value
        )
    }

    fun triggerManualRepair(buildId: Long, logs: String) {
        val project = activeProject.value ?: return
        val prefs = preferences.value
        val engine = prefs.defaultAiEngine
        val hasKey = if (engine == AiEngine.GEMINI) prefs.hasGeminiKey else prefs.hasGroqKey
        if (!hasKey) {
            _statusBanner.value = "Add your ${engine.displayName} API key in Settings to run AI repair."
            return
        }
        coordinator.triggerManualRepair(
            project = project,
            buildHistoryId = buildId,
            errorLogs = logs,
            aiEngine = engine,
            buildType = _selectedBuildType.value
        )
    }

    fun stopRepair() {
        coordinator.stopRepair()
    }

    // --- File Manager Operations ---

    fun openDirectory(relativeDir: String) {
        val project = activeProject.value ?: return
        loadDirectory(project, relativeDir)
    }

    fun navigateUpDirectory() {
        val current = _fileBrowserState.value.currentDir
        if (current.isBlank()) return
        val parent = current.substringBeforeLast('/', "")
        openDirectory(parent)
    }

    private fun loadDirectory(project: ImportedProjectEntity, relativeDir: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val root = File(project.rootPath)
            val backup = File(project.backupPath)
            val entries = ProjectFileManager.listEntries(root, backup, relativeDir)
            val modified = ProjectFileManager.getModifiedFiles(root, backup)
            _fileBrowserState.update {
                it.copy(
                    currentDir = relativeDir,
                    entries = entries,
                    modifiedFiles = modified
                )
            }
        }
    }

    fun openFile(relativePath: String) {
        val project = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val content = ProjectFileManager.readTextFile(File(project.rootPath), relativePath)
            val orig = ProjectFileManager.readTextFile(File(project.backupPath), relativePath)
            _fileBrowserState.update {
                it.copy(
                    openFilePath = relativePath,
                    openFileContent = content,
                    originalFileContent = orig,
                    isDirty = false
                )
            }
        }
    }

    fun closeOpenFile() {
        _fileBrowserState.update {
            it.copy(openFilePath = null, openFileContent = "", originalFileContent = "", isDirty = false)
        }
    }

    fun updateOpenFileContent(newText: String) {
        _fileBrowserState.update {
            it.copy(openFileContent = newText, isDirty = true)
        }
    }

    fun saveOpenFile() {
        val project = activeProject.value ?: return
        val path = _fileBrowserState.value.openFilePath ?: return
        val content = _fileBrowserState.value.openFileContent
        viewModelScope.launch(Dispatchers.IO) {
            ProjectFileManager.writeTextFile(File(project.rootPath), path, content)
            val summary = ProjectAnalyzer.analyze(
                File(project.rootPath),
                project.name,
                ImportType.valueOf(project.importType)
            )
            db.projectDao().updateProject(
                project.copy(
                    totalLines = summary.totalLines,
                    sizeBytes = summary.totalSizeBytes,
                    updatedAt = System.currentTimeMillis()
                )
            )
            _fileBrowserState.update { it.copy(isDirty = false) }
            loadDirectory(project, _fileBrowserState.value.currentDir)
            _statusBanner.value = "Saved $path"
        }
    }

    fun createNewFileOrFolder(name: String, isDirectory: Boolean) {
        val project = activeProject.value ?: return
        val clean = name.trim().trimStart('/')
        if (clean.isBlank()) return
        val base = _fileBrowserState.value.currentDir
        val relPath = if (base.isBlank()) clean else "$base/$clean"
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                ProjectFileManager.createFileOrFolder(File(project.rootPath), relPath, isDirectory)
            }.onSuccess {
                loadDirectory(project, base)
                if (!isDirectory) openFile(relPath)
                _statusBanner.value = "Created $relPath"
            }.onFailure {
                _statusBanner.value = "Create failed: ${it.message}"
            }
        }
    }

    fun deleteFileEntry(relativePath: String) {
        val project = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = ProjectFileManager.deleteEntry(File(project.rootPath), relativePath)
            if (deleted) {
                if (_fileBrowserState.value.openFilePath == relativePath) closeOpenFile()
                loadDirectory(project, _fileBrowserState.value.currentDir)
                _statusBanner.value = "Deleted $relativePath (original preserved in backup)"
            }
        }
    }

    fun restoreFileFromBackup(relativePath: String) {
        val project = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val restored = ProjectFileManager.restoreFileFromBackup(
                File(project.rootPath),
                File(project.backupPath),
                relativePath
            )
            if (restored) {
                if (_fileBrowserState.value.openFilePath == relativePath) {
                    openFile(relativePath)
                }
                loadDirectory(project, _fileBrowserState.value.currentDir)
                _statusBanner.value = "Restored original $relativePath"
            } else {
                _statusBanner.value = "No backup found for $relativePath"
            }
        }
    }

    fun restoreWholeProjectBackup() {
        val project = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            ProjectFileManager.restoreAllFromBackup(File(project.rootPath), File(project.backupPath))
            closeOpenFile()
            loadDirectory(project, "")
            refreshReadiness(project)
            _statusBanner.value = "Restored entire project to original imported backup"
        }
    }

    fun updateSearch(query: String, codeSearchMode: Boolean) {
        val project = activeProject.value ?: return
        _fileBrowserState.update { it.copy(searchQuery = query, isCodeSearchMode = codeSearchMode) }
        viewModelScope.launch(Dispatchers.IO) {
            val root = File(project.rootPath)
            if (query.isBlank()) {
                _fileBrowserState.update {
                    it.copy(fileSearchResults = emptyList(), codeSearchResults = emptyList())
                }
            } else if (codeSearchMode) {
                val matches = ProjectFileManager.searchCode(root, query)
                _fileBrowserState.update { it.copy(codeSearchResults = matches) }
            } else {
                val files = ProjectFileManager.searchFileNames(root, query)
                _fileBrowserState.update { it.copy(fileSearchResults = files) }
            }
        }
    }

    // --- APK Inspection & Live Preview (Appetize) ---

    private fun refreshApkInspectionForProject(project: ImportedProjectEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val candidate = findLatestApkFile(project)
            _apkInspection.value = candidate?.let { ApkInspector.inspect(it) }
        }
    }

    fun inspectSpecificApk(filePath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = File(filePath)
            if (file.exists()) {
                _apkInspection.value = ApkInspector.inspect(file)
            }
        }
    }

    fun findLatestApkFile(project: ImportedProjectEntity? = activeProject.value): File? {
        val recentBuildApk = buildHistory.value
            .firstOrNull {
                (project == null || it.projectId == project.id) &&
                    it.localArtifactPath.endsWith(".apk", ignoreCase = true) &&
                    File(it.localArtifactPath).exists()
            }?.localArtifactPath?.let { File(it) }
        if (recentBuildApk != null) return recentBuildApk

        if (project != null) {
            return File(project.rootPath).walkTopDown()
                .firstOrNull { it.isFile && it.extension.equals("apk", ignoreCase = true) }
        }
        return null
    }

    fun uploadApkToAppetize(apkFile: File?) {
        val target = apkFile ?: findLatestApkFile()
        if (target == null || !target.exists()) {
            _livePreview.update {
                it.copy(errorMessage = "No APK file available. Import an APK or complete a cloud APK build first.")
            }
            return
        }
        viewModelScope.launch {
            _livePreview.update {
                it.copy(
                    isUploading = true,
                    apkName = target.name,
                    statusMessage = "Uploading ${target.name} to Appetize...",
                    errorMessage = null
                )
            }
            appetizeRepository.uploadApkForPreview(target)
                .onSuccess { resp ->
                    val embedUrl = appetizeRepository.buildEmbedUrl(resp.publicKey)
                    _livePreview.value = LivePreviewSession(
                        publicKey = resp.publicKey,
                        previewUrl = embedUrl,
                        manageUrl = resp.manageURL ?: "https://appetize.io/app/${resp.publicKey}",
                        apkName = target.name,
                        statusMessage = "Live session ready (${resp.publicKey})",
                        isUploading = false,
                        errorMessage = null
                    )
                    // Link preview key to latest build if matching
                    buildHistory.value.firstOrNull { it.localArtifactPath == target.absolutePath }?.let { build ->
                        withContext(Dispatchers.IO) {
                            db.buildHistoryDao().updateBuild(
                                build.copy(
                                    appetizePublicKey = resp.publicKey,
                                    appetizePreviewUrl = embedUrl
                                )
                            )
                        }
                    }
                }
                .onFailure { err ->
                    _livePreview.update {
                        it.copy(
                            isUploading = false,
                            statusMessage = "Appetize upload failed",
                            errorMessage = err.message ?: "Unknown upload error"
                        )
                    }
                }
        }
    }

    // --- Settings, Credentials & Release Signing ---

    fun verifyAndSaveGithubToken(token: String) {
        viewModelScope.launch {
            _isVerifyingGithub.value = true
            githubRepository.verifyConnection(token)
                .onSuccess { user ->
                    credentialStore.saveGithubCredentials(token, user.login)
                    _statusBanner.value = "Connected GitHub account: @${user.login}"
                }
                .onFailure { err ->
                    _statusBanner.value = "GitHub connection failed: ${err.message}"
                }
            _isVerifyingGithub.value = false
        }
    }

    fun disconnectGithub() {
        viewModelScope.launch {
            credentialStore.clearGithubCredentials()
            _statusBanner.value = "Disconnected GitHub credentials"
        }
    }

    fun saveApiKeys(geminiKey: String, groqKey: String, appetizeToken: String) {
        viewModelScope.launch {
            if (geminiKey.isNotBlank()) credentialStore.saveGeminiKey(geminiKey)
            if (groqKey.isNotBlank()) credentialStore.saveGroqKey(groqKey)
            if (appetizeToken.isNotBlank()) credentialStore.saveAppetizeToken(appetizeToken)
            _statusBanner.value = "Encrypted API keys updated"
        }
    }

    fun clearSpecificKey(type: String) {
        viewModelScope.launch {
            when (type) {
                "gemini" -> credentialStore.saveGeminiKey("")
                "groq" -> credentialStore.saveGroqKey("")
                "appetize" -> credentialStore.saveAppetizeToken("")
                "all" -> credentialStore.clearAllSecrets()
            }
            _statusBanner.value = "Cleared saved credential"
        }
    }

    fun saveStudioSettings(
        engine: AiEngine,
        autoRepair: Boolean,
        maxRetries: Int,
        defaultBuildType: BuildType,
        privateRepos: Boolean
    ) {
        viewModelScope.launch {
            credentialStore.savePreferences(engine, autoRepair, maxRetries, defaultBuildType, privateRepos)
            _selectedBuildType.value = defaultBuildType
            _statusBanner.value = "Studio preferences saved"
        }
    }

    fun generateReleaseKeystore(
        alias: String,
        storePass: String,
        keyPass: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val cleanAlias = alias.trim().ifBlank { "upload" }
                val keystoreDir = File(getApplication<Application>().filesDir, "keystores").apply { mkdirs() }
                val dest = File(keystoreDir, "release_keystore.p12")
                KeystoreManager.generatePkcs12Keystore(
                    outputFile = dest,
                    alias = cleanAlias,
                    storePassword = storePass,
                    keyPassword = keyPass,
                    commonName = activeProject.value?.name ?: "Mohasin APK Build Studio"
                )
                credentialStore.saveSigningConfig(
                    keystoreFile = dest,
                    keystoreDisplayName = "mohasin-release.p12",
                    alias = cleanAlias,
                    storePassword = storePass,
                    keyPassword = keyPass
                )
                _statusBanner.value = "Generated & encrypted Release Keystore (alias '$cleanAlias')"
            }.onFailure { err ->
                _statusBanner.value = "Keystore generation failed: ${err.message}"
            }
        }
    }

    fun resolveUriFileName(uri: Uri): String = resolveFileName(uri)

    fun importAndSaveSigningConfig(
        keystoreUri: Uri?,
        alias: String,
        storePass: String,
        keyPass: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                var savedFile: File? = credentialStore.getKeystoreFile()
                var displayName = preferences.value.keystoreFileName

                if (keystoreUri != null) {
                    val name = resolveFileName(keystoreUri)
                    val keystoreDir = File(getApplication<Application>().filesDir, "keystores").apply { mkdirs() }
                    val dest = File(keystoreDir, "release_keystore.bin")
                    getApplication<Application>().contentResolver.openInputStream(keystoreUri)?.use { input ->
                        FileOutputStream(dest).use { out -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Cannot read selected keystore file.")
                    savedFile = dest
                    displayName = name
                }

                require(savedFile != null && savedFile.exists()) { "Select a keystore (.jks / .p12) file." }
                require(alias.isNotBlank()) { "Enter key alias." }
                require(storePass.isNotBlank()) { "Enter keystore password." }
                require(keyPass.isNotBlank()) { "Enter key password." }

                // Best-effort PKCS12 local verification (JKS may require BouncyCastle/desktop JDK)
                if (displayName.endsWith(".p12", ignoreCase = true) ||
                    displayName.endsWith(".pfx", ignoreCase = true)
                ) {
                    val ks = KeyStore.getInstance("PKCS12")
                    savedFile.inputStream().use { ks.load(it, storePass.toCharArray()) }
                    require(ks.containsAlias(alias.trim())) {
                        "Alias '${alias.trim()}' not found inside keystore."
                    }
                }

                credentialStore.saveSigningConfig(savedFile, displayName, alias, storePass, keyPass)
                _statusBanner.value = "Release signing keystore encrypted & saved locally"
            }.onFailure { err ->
                _statusBanner.value = "Signing config error: ${err.message}"
            }
        }
    }

    suspend fun getKeystoreBase64ForSecrets(): String = withContext(Dispatchers.IO) {
        val file = credentialStore.getKeystoreFile() ?: return@withContext ""
        Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
    }

    fun clearSigningConfig() {
        viewModelScope.launch {
            credentialStore.clearSigningConfig()
            _statusBanner.value = "Removed local signing credentials"
        }
    }

    // --- Export / Share Helpers ---

    fun buildShareFileIntent(file: File): Intent {
        val app = getApplication<Application>()
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        val mime = when (file.extension.lowercase()) {
            "apk" -> "application/vnd.android.package-archive"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun exportActiveProjectZip(onReady: (File) -> Unit) {
        val project = activeProject.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val outZip = File(getApplication<Application>().cacheDir, "${project.name.replace(" ", "_")}.zip")
            ProjectFileManager.zipProjectDirectory(File(project.rootPath), outZip)
            withContext(Dispatchers.Main) {
                onReady(outZip)
            }
        }
    }

    fun parseStringList(json: String): List<String> =
        runCatching { stringListAdapter.fromJson(json) }.getOrNull() ?: emptyList()

    fun parseDiffList(json: String): List<FileChangeDiff> =
        runCatching { diffListAdapter.fromJson(json) }.getOrNull() ?: emptyList()

    private fun resolveFileName(uri: Uri): String {
        val cr = getApplication<Application>().contentResolver
        cr.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx) ?: "release.keystore"
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "release.keystore"
    }
}
