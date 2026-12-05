package com.example.domain.model

enum class ImportType(val label: String) {
    GRADLE_ZIP("Android Gradle ZIP"),
    APK("APK Package"),
    HTML("HTML App"),
    ARCHIVE_ZIP("ZIP Archive")
}

enum class BuildType(
    val displayName: String,
    val workflowInput: String,
    val gradleTask: String,
    val extension: String
) {
    DEBUG_APK("Debug APK", "debug_apk", "assembleDebug", "apk"),
    RELEASE_APK("Signed Release APK", "release_apk", "assembleRelease", "apk"),
    RELEASE_AAB("Android App Bundle (.AAB)", "release_aab", "bundleRelease", "aab")
}

enum class BuildStatus(val label: String) {
    IDLE("Idle"),
    PREPARING("Preparing Repo"),
    QUEUED("Queued"),
    IN_PROGRESS("Building"),
    SUCCESS("Succeeded"),
    FAILED("Failed"),
    REPAIRING("AI Repairing"),
    CANCELLED("Cancelled")
}

enum class AiEngine(val displayName: String, val modelLabel: String) {
    GEMINI("Google Gemini", "gemini-2.5-flash"),
    GROQ("Groq Cloud", "llama-3.3-70b-versatile")
}

enum class RepairStatus(val label: String) {
    APPLIED("Patch Applied"),
    VERIFIED_FIXED("Verified Fixed"),
    STILL_FAILING("Build Still Failing"),
    ROLLED_BACK("Restored Backup"),
    STOPPED("Stopped")
}

enum class ReadinessSeverity {
    GREEN,
    YELLOW,
    RED
}

data class ReadinessCheckItem(
    val id: String,
    val title: String,
    val severity: ReadinessSeverity,
    val message: String,
    val fixHint: String? = null,
    val canAutoFix: Boolean = false
)

data class ProjectAnalysisSummary(
    val projectName: String,
    val packageId: String,
    val importType: ImportType,
    val hasGradleBuild: Boolean,
    val hasGradleKts: Boolean,
    val hasManifest: Boolean,
    val hasGradleWrapper: Boolean,
    val gradleVersion: String,
    val agpVersion: String,
    val kotlinVersion: String,
    val compileSdk: String,
    val minSdk: String,
    val targetSdk: String,
    val dependencies: List<String>,
    val fileCount: Int,
    val totalLines: Int,
    val totalSizeBytes: Long,
    val modules: List<String>
)

data class FileBrowserEntry(
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val isModified: Boolean = false,
    val childCount: Int = 0
)

data class CodeSearchResult(
    val relativePath: String,
    val lineNumber: Int,
    val previewLine: String
)

data class DiffLine(
    val type: DiffLineType,
    val lineNumber: Int,
    val content: String
)

enum class DiffLineType {
    CONTEXT,
    REMOVED,
    ADDED
}

data class FileChangeDiff(
    val relativePath: String,
    val beforeContent: String,
    val afterContent: String,
    val diffLines: List<DiffLine>
)

data class ApkInspectionInfo(
    val fileName: String,
    val filePath: String,
    val fileSizeBytes: Long,
    val entryCount: Int,
    val dexCount: Int,
    val nativeAbis: List<String>,
    val hasManifest: Boolean,
    val hasResourcesArsc: Boolean,
    val isSigned: Boolean,
    val signatureSchemes: List<String>,
    val extractedStringsHint: List<String>,
    val estimatedPackageId: String
)

data class ErrorDiagnosis(
    val category: String,
    val summary: String,
    val keyLogLines: List<String>,
    val suspectedFiles: List<String>
)

data class AiFilePatch(
    val path: String,
    val content: String,
    val reason: String = ""
)

data class AiRepairProposal(
    val engine: AiEngine,
    val rootCause: String,
    val errorCategory: String,
    val explanation: String,
    val patches: List<AiFilePatch>
)

data class StudioPreferences(
    val githubUsername: String = "",
    val hasGithubToken: Boolean = false,
    val hasGeminiKey: Boolean = false,
    val hasGroqKey: Boolean = false,
    val hasAppetizeToken: Boolean = false,
    val defaultAiEngine: AiEngine = AiEngine.GEMINI,
    val autoRepairEnabled: Boolean = true,
    val maxRetryLimit: Int = 3,
    val defaultBuildType: BuildType = BuildType.DEBUG_APK,
    val privateReposByDefault: Boolean = true,
    val keystoreFileName: String = "",
    val keystoreAlias: String = "",
    val hasKeystorePassword: Boolean = false,
    val hasKeyPassword: Boolean = false
)

data class LivePreviewSession(
    val publicKey: String = "",
    val previewUrl: String = "",
    val manageUrl: String = "",
    val apkName: String = "",
    val statusMessage: String = "No preview uploaded yet",
    val isUploading: Boolean = false,
    val errorMessage: String? = null
)
