package com.example.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.BuildHistoryEntity
import com.example.data.local.ImportedProjectEntity
import com.example.data.local.RepairHistoryEntity
import com.example.data.local.SecureCredentialStore
import com.example.data.local.StudioDatabase
import com.example.data.project.BuildReadinessChecker
import com.example.data.project.ProjectAnalyzer
import com.example.data.project.ProjectFileManager
import com.example.data.remote.AiRepairService
import com.example.data.remote.BuildErrorDiagnoser
import com.example.data.remote.GitHubRepository
import com.example.domain.model.AiEngine
import com.example.domain.model.BuildStatus
import com.example.domain.model.BuildType
import com.example.domain.model.ErrorDiagnosis
import com.example.domain.model.FileChangeDiff
import com.example.domain.model.ImportType
import com.example.domain.model.RepairStatus
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class ActiveBuildSession(
    val isRunning: Boolean = false,
    val buildHistoryId: Long = 0L,
    val projectId: Long = 0L,
    val projectName: String = "",
    val buildType: BuildType = BuildType.DEBUG_APK,
    val status: BuildStatus = BuildStatus.IDLE,
    val progress: Float = 0f,
    val stepMessage: String = "Ready for cloud compilation",
    val githubRepoFullName: String = "",
    val githubRunId: Long = 0L,
    val githubRunUrl: String = "",
    val currentLogs: String = "",
    val diagnosis: ErrorDiagnosis? = null,
    val isRepairing: Boolean = false,
    val currentAttempt: Int = 0,
    val maxAttempts: Int = 3,
    val latestDiffs: List<FileChangeDiff> = emptyList(),
    val latestExplanation: String = "",
    val artifactPath: String = "",
    val errorMessage: String? = null
)

class BuildMonitorWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        // Keeps an OS-managed WorkManager constraint record alive while BuildRepairCoordinator executes
        val buildId = inputData.getLong("build_history_id", 0L)
        if (buildId == 0L) return Result.success()
        var checks = 0
        while (checks < 180) {
            val session = BuildRepairCoordinatorHolder.get(applicationContext).session.value
            if (!session.isRunning && session.buildHistoryId == buildId) {
                return Result.success()
            }
            delay(5000L)
            checks++
        }
        return Result.success()
    }
}

object BuildRepairCoordinatorHolder {
    @Volatile
    private var instance: BuildRepairCoordinator? = null

    fun get(context: Context): BuildRepairCoordinator {
        return instance ?: synchronized(this) {
            instance ?: BuildRepairCoordinator(context.applicationContext).also { instance = it }
        }
    }
}

class BuildRepairCoordinator(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = StudioDatabase.getInstance(context)
    private val credentialStore = SecureCredentialStore(context)
    private val githubRepo = GitHubRepository(context, credentialStore)
    private val aiRepairService = AiRepairService(credentialStore)

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val stringListAdapter = moshi.adapter<List<String>>(
        Types.newParameterizedType(List::class.java, String::class.java)
    )
    private val diffListAdapter = moshi.adapter<List<FileChangeDiff>>(
        Types.newParameterizedType(List::class.java, FileChangeDiff::class.java)
    )

    private val _session = MutableStateFlow(ActiveBuildSession())
    val session: StateFlow<ActiveBuildSession> = _session.asStateFlow()

    private var activeJob: Job? = null
    @Volatile
    private var stopRequested = false

    fun startCloudBuild(
        project: ImportedProjectEntity,
        buildType: BuildType,
        aiEngine: AiEngine,
        autoRepair: Boolean,
        maxRetries: Int,
        preferredJdk: String = "Auto"
    ) {
        if (_session.value.isRunning) return
        stopRequested = false

        activeJob = scope.launch {
            var buildId = 0L
            try {
                val prefs = credentialStore.preferencesFlow.first()
                val projectDir = File(project.rootPath)
                require(projectDir.exists()) { "Project directory missing on disk." }

                val effectiveJdk = if (preferredJdk == "Auto") {
                    BuildReadinessChecker.detectRecommendedJdk(projectDir)
                } else preferredJdk

                _session.value = ActiveBuildSession(
                    isRunning = true,
                    projectId = project.id,
                    projectName = project.name,
                    buildType = buildType,
                    status = BuildStatus.PREPARING,
                    progress = 0.08f,
                    stepMessage = "Connecting to GitHub (JDK $effectiveJdk) & preparing private repository...",
                    maxAttempts = maxRetries
                )

                val repo = if (project.githubOwner.isNotBlank() && project.githubRepo.isNotBlank()) {
                    githubRepo.ensurePrivateRepo(project.githubRepo, prefs.privateReposByDefault)
                        .getOrThrow()
                } else {
                    githubRepo.ensurePrivateRepo(project.name, prefs.privateReposByDefault)
                        .getOrThrow()
                }

                val owner = repo.fullName.substringBefore('/')
                val repoName = repo.name
                val branch = repo.defaultBranch

                db.projectDao().updateProject(
                    project.copy(
                        githubOwner = owner,
                        githubRepo = repoName,
                        defaultBranch = branch,
                        updatedAt = System.currentTimeMillis()
                    )
                )

                buildId = db.buildHistoryDao().insertBuild(
                    BuildHistoryEntity(
                        projectId = project.id,
                        projectName = project.name,
                        buildType = buildType.name,
                        githubOwner = owner,
                        githubRepo = repoName,
                        status = BuildStatus.PREPARING.name,
                        statusDetail = "Uploading project workspace & workflow"
                    )
                )

                enqueueWorkManagerMonitor(buildId)

                if (buildType != BuildType.DEBUG_APK) {
                    _session.update {
                        it.copy(
                            progress = 0.16f,
                            stepMessage = "Encrypting & syncing Release Signing secrets to GitHub..."
                        )
                    }
                    val keystoreFile = credentialStore.getKeystoreFile()
                        ?: throw IllegalStateException("Release keystore file not found on device.")
                    val alias = credentialStore.getKeystoreAlias()
                    val storePass = credentialStore.getKeystorePassword()
                    val keyPass = credentialStore.getKeyPassword()
                    githubRepo.syncSigningSecrets(
                        owner = owner,
                        repo = repoName,
                        keystoreFile = keystoreFile,
                        storePassword = storePass,
                        alias = alias,
                        keyPassword = keyPass
                    ).getOrThrow()
                }

                _session.update {
                    it.copy(
                        buildHistoryId = buildId,
                        githubRepoFullName = repo.fullName,
                        progress = 0.22f,
                        stepMessage = "Pushing project source & GitHub Actions workflow (JDK $effectiveJdk)..."
                    )
                }

                githubRepo.pushProjectAndWorkflow(
                    owner = owner,
                    repo = repoName,
                    branch = branch,
                    projectDir = projectDir,
                    commitMessage = "Upload project workspace via Mohasin APK Build Studio",
                    defaultJavaVersion = effectiveJdk
                ).getOrThrow()

                executeBuildAndRepairLoop(
                    project = project,
                    owner = owner,
                    repoName = repoName,
                    branch = branch,
                    buildId = buildId,
                    buildType = buildType,
                    javaVersion = effectiveJdk,
                    aiEngine = aiEngine,
                    autoRepair = autoRepair,
                    maxRetries = maxRetries
                )
            } catch (_: CancellationException) {
                if (buildId > 0L) {
                    db.buildHistoryDao().getBuildById(buildId)?.let { existing ->
                        db.buildHistoryDao().updateBuild(
                            existing.copy(status = BuildStatus.CANCELLED.name, statusDetail = "Stopped by user")
                        )
                    }
                }
                _session.update {
                    it.copy(
                        isRunning = false,
                        isRepairing = false,
                        status = BuildStatus.CANCELLED,
                        stepMessage = "Build & repair stopped by user"
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Unexpected cloud build error"
                if (buildId > 0L) {
                    db.buildHistoryDao().getBuildById(buildId)?.let { existing ->
                        db.buildHistoryDao().updateBuild(
                            existing.copy(
                                status = BuildStatus.FAILED.name,
                                statusDetail = msg,
                                errorLogs = msg
                            )
                        )
                    }
                }
                _session.update {
                    it.copy(
                        isRunning = false,
                        isRepairing = false,
                        status = BuildStatus.FAILED,
                        stepMessage = msg,
                        errorMessage = msg
                    )
                }
            }
        }
    }

    fun triggerManualRepair(
        project: ImportedProjectEntity,
        buildHistoryId: Long,
        errorLogs: String,
        aiEngine: AiEngine,
        buildType: BuildType
    ) {
        if (_session.value.isRunning) return
        stopRequested = false

        activeJob = scope.launch {
            try {
                val projectDir = File(project.rootPath)
                val owner = project.githubOwner
                val repoName = project.githubRepo
                require(owner.isNotBlank() && repoName.isNotBlank()) {
                    "Project has not been pushed to a GitHub repository yet. Start a cloud build first."
                }

                _session.value = ActiveBuildSession(
                    isRunning = true,
                    isRepairing = true,
                    buildHistoryId = buildHistoryId,
                    projectId = project.id,
                    projectName = project.name,
                    buildType = buildType,
                    status = BuildStatus.REPAIRING,
                    progress = 0.25f,
                    currentAttempt = 1,
                    maxAttempts = 1,
                    stepMessage = "Analyzing error logs with ${aiEngine.displayName}...",
                    githubRepoFullName = "$owner/$repoName",
                    currentLogs = errorLogs
                )

                val diagnosis = BuildErrorDiagnoser.diagnose(errorLogs, projectDir)
                _session.update { it.copy(diagnosis = diagnosis, progress = 0.4f) }

                val proposal = aiRepairService.generateRepairProposal(
                    engine = aiEngine,
                    projectDir = projectDir,
                    rawErrorLogs = errorLogs,
                    diagnosis = diagnosis
                ).getOrThrow()

                val diffs = applyPatchesWithBackup(projectDir, File(project.backupPath), proposal.patches)
                val changedPaths = diffs.map { it.relativePath }

                val repairId = db.repairHistoryDao().insertRepair(
                    RepairHistoryEntity(
                        projectId = project.id,
                        buildHistoryId = buildHistoryId,
                        attemptNumber = 1,
                        aiEngine = aiEngine.name,
                        errorCategory = proposal.errorCategory,
                        rootCause = proposal.rootCause,
                        explanation = proposal.explanation,
                        changedFilesJson = stringListAdapter.toJson(changedPaths),
                        diffsJson = diffListAdapter.toJson(diffs),
                        status = RepairStatus.APPLIED.name
                    )
                )

                _session.update {
                    it.copy(
                        latestDiffs = diffs,
                        latestExplanation = proposal.explanation,
                        progress = 0.6f,
                        stepMessage = "Pushing AI patches (${changedPaths.size} file(s)) & verifying build..."
                    )
                }

                githubRepo.pushProjectAndWorkflow(
                    owner = owner,
                    repo = repoName,
                    branch = project.defaultBranch,
                    projectDir = projectDir,
                    commitMessage = "AI build repair (${aiEngine.displayName}): ${proposal.errorCategory}",
                    onlyRelativePaths = changedPaths.toSet()
                ).getOrThrow()

                val effectiveJdk = BuildReadinessChecker.detectRecommendedJdk(projectDir)
                val verifyRun = githubRepo.triggerBuildWorkflow(
                    owner, repoName, project.defaultBranch, buildType, effectiveJdk
                ).getOrThrow()
                val outcome = pollBuildUntilComplete(owner, repoName, verifyRun.id, buildHistoryId)

                val repairRow = db.repairHistoryDao().getRepairById(repairId)
                if (outcome.conclusion == "success") {
                    if (repairRow != null) {
                        db.repairHistoryDao().updateRepair(repairRow.copy(status = RepairStatus.VERIFIED_FIXED.name))
                    }
                    finalizeSuccessBuild(owner, repoName, outcome.id, buildHistoryId, project.name)
                } else {
                    val logs = githubRepo.fetchRunFailureLogs(owner, repoName, outcome.id).getOrDefault("")
                    if (repairRow != null) {
                        db.repairHistoryDao().updateRepair(repairRow.copy(status = RepairStatus.STILL_FAILING.name))
                    }
                    finalizeFailedBuild(buildHistoryId, logs, 1, "Verification build failed after manual AI repair.")
                }
            } catch (e: Exception) {
                _session.update {
                    it.copy(
                        isRunning = false,
                        isRepairing = false,
                        status = BuildStatus.FAILED,
                        stepMessage = e.message ?: "Manual repair failed",
                        errorMessage = e.message
                    )
                }
            }
        }
    }

    fun stopRepair() {
        stopRequested = true
        activeJob?.cancel()
        _session.update {
            it.copy(
                isRunning = false,
                isRepairing = false,
                status = BuildStatus.CANCELLED,
                stepMessage = "Build & AI repair stopped"
            )
        }
    }

    private suspend fun executeBuildAndRepairLoop(
        project: ImportedProjectEntity,
        owner: String,
        repoName: String,
        branch: String,
        buildId: Long,
        buildType: BuildType,
        javaVersion: String,
        aiEngine: AiEngine,
        autoRepair: Boolean,
        maxRetries: Int
    ) {
        val projectDir = File(project.rootPath)
        val backupDir = File(project.backupPath)
        var attempt = 0
        var lastRepairId: Long? = null

        while (true) {
            if (stopRequested) throw CancellationException()

            _session.update {
                it.copy(
                    status = BuildStatus.QUEUED,
                    progress = 0.35f,
                    stepMessage = if (attempt == 0) "Triggering GitHub Actions (${buildType.displayName}, JDK $javaVersion)..."
                    else "Triggering verification build (repair attempt $attempt/$maxRetries)..."
                )
            }

            val run = githubRepo.triggerBuildWorkflow(owner, repoName, branch, buildType, javaVersion).getOrThrow()
            db.buildHistoryDao().getBuildById(buildId)?.let { row ->
                db.buildHistoryDao().updateBuild(
                    row.copy(
                        githubRunId = run.id,
                        githubRunUrl = run.htmlUrl,
                        status = BuildStatus.IN_PROGRESS.name,
                        repairAttempts = attempt
                    )
                )
            }

            _session.update {
                it.copy(
                    githubRunId = run.id,
                    githubRunUrl = run.htmlUrl,
                    status = BuildStatus.IN_PROGRESS,
                    progress = 0.55f,
                    stepMessage = "Compiling on GitHub Actions runner (#${run.id})..."
                )
            }

            val completed = pollBuildUntilComplete(owner, repoName, run.id, buildId)
            if (completed.conclusion == "success") {
                if (lastRepairId != null) {
                    db.repairHistoryDao().getRepairById(lastRepairId)?.let { rep ->
                        db.repairHistoryDao().updateRepair(rep.copy(status = RepairStatus.VERIFIED_FIXED.name))
                    }
                }
                // Refresh project stats after any repairs
                val summary = ProjectAnalyzer.analyze(projectDir, project.name, ImportType.valueOf(project.importType))
                db.projectDao().updateProject(
                    project.copy(
                        fileCount = summary.fileCount,
                        totalLines = summary.totalLines,
                        sizeBytes = summary.totalSizeBytes,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                finalizeSuccessBuild(owner, repoName, completed.id, buildId, project.name)
                return
            }

            // Build failed — fetch complete logs
            _session.update {
                it.copy(
                    progress = 0.7f,
                    stepMessage = "Build failed (#${completed.id}). Retrieving failure logs..."
                )
            }
            val logs = githubRepo.fetchRunFailureLogs(owner, repoName, completed.id)
                .getOrElse { "Failed to retrieve logs: ${it.message}" }
            val diagnosis = BuildErrorDiagnoser.diagnose(logs, projectDir)

            if (lastRepairId != null) {
                db.repairHistoryDao().getRepairById(lastRepairId)?.let { rep ->
                    db.repairHistoryDao().updateRepair(rep.copy(status = RepairStatus.STILL_FAILING.name))
                }
            }

            if (!autoRepair || attempt >= maxRetries || stopRequested) {
                finalizeFailedBuild(
                    buildId = buildId,
                    logs = logs,
                    attempts = attempt,
                    detail = if (!autoRepair) "Build failed (auto-repair disabled)."
                    else "Reached maximum AI repair retry limit ($maxRetries).",
                    diagnosis = diagnosis
                )
                return
            }

            attempt++
            _session.update {
                it.copy(
                    isRepairing = true,
                    status = BuildStatus.REPAIRING,
                    currentAttempt = attempt,
                    currentLogs = logs,
                    diagnosis = diagnosis,
                    progress = 0.78f,
                    stepMessage = "AI Repair ($attempt/$maxRetries): Diagnosing ${diagnosis.category} via ${aiEngine.displayName}..."
                )
            }

            val proposal = aiRepairService.generateRepairProposal(
                engine = aiEngine,
                projectDir = projectDir,
                rawErrorLogs = logs,
                diagnosis = diagnosis
            ).getOrThrow()

            val diffs = applyPatchesWithBackup(projectDir, backupDir, proposal.patches)
            val changedPaths = diffs.map { it.relativePath }

            lastRepairId = db.repairHistoryDao().insertRepair(
                RepairHistoryEntity(
                    projectId = project.id,
                    buildHistoryId = buildId,
                    attemptNumber = attempt,
                    aiEngine = aiEngine.name,
                    errorCategory = proposal.errorCategory,
                    rootCause = proposal.rootCause,
                    explanation = proposal.explanation,
                    changedFilesJson = stringListAdapter.toJson(changedPaths),
                    diffsJson = diffListAdapter.toJson(diffs),
                    status = RepairStatus.APPLIED.name
                )
            )

            _session.update {
                it.copy(
                    latestDiffs = diffs,
                    latestExplanation = proposal.explanation,
                    progress = 0.86f,
                    stepMessage = "Committing AI fix (${changedPaths.size} file(s)) to GitHub..."
                )
            }

            githubRepo.pushProjectAndWorkflow(
                owner = owner,
                repo = repoName,
                branch = branch,
                projectDir = projectDir,
                commitMessage = "AI repair #$attempt (${aiEngine.displayName}): ${proposal.errorCategory}",
                onlyRelativePaths = changedPaths.toSet()
            ).getOrThrow()
        }
    }

    private suspend fun pollBuildUntilComplete(
        owner: String,
        repoName: String,
        runId: Long,
        buildId: Long
    ): com.example.data.remote.WorkflowRunDto {
        var polls = 0
        while (true) {
            if (stopRequested) throw CancellationException()
            val run = githubRepo.getWorkflowRun(owner, repoName, runId).getOrThrow()
            if (run.status == "completed") {
                return run
            }
            val pct = (0.45f + (polls.coerceAtMost(20) * 0.015f)).coerceAtMost(0.75f)
            _session.update {
                it.copy(
                    status = if (run.status == "queued") BuildStatus.QUEUED else BuildStatus.IN_PROGRESS,
                    progress = pct,
                    stepMessage = "GitHub Actions status: ${run.status ?: "in_progress"} (Run #$runId)..."
                )
            }
            db.buildHistoryDao().getBuildById(buildId)?.let { row ->
                db.buildHistoryDao().updateBuild(
                    row.copy(status = BuildStatus.IN_PROGRESS.name, statusDetail = "Runner status: ${run.status}")
                )
            }
            delay(8000L)
            polls++
        }
    }

    private suspend fun finalizeSuccessBuild(
        owner: String,
        repoName: String,
        runId: Long,
        buildId: Long,
        projectName: String
    ) {
        _session.update {
            it.copy(
                progress = 0.9f,
                stepMessage = "Build succeeded! Downloading APK/AAB artifact..."
            )
        }
        val artifacts = githubRepo.listArtifacts(owner, repoName, runId).getOrDefault(emptyList())
        val targetArtifact = artifacts.firstOrNull { !it.expired }
        var downloadedPath = ""
        if (targetArtifact != null) {
            val file = githubRepo.downloadAndExtractArtifact(owner, repoName, targetArtifact, projectName)
                .getOrNull()
            if (file != null) downloadedPath = file.absolutePath
        }

        db.buildHistoryDao().getBuildById(buildId)?.let { row ->
            db.buildHistoryDao().updateBuild(
                row.copy(
                    status = BuildStatus.SUCCESS.name,
                    statusDetail = if (downloadedPath.isNotBlank()) "Build succeeded & artifact ready" else "Build succeeded",
                    artifactId = targetArtifact?.id ?: 0L,
                    artifactName = targetArtifact?.name.orEmpty(),
                    artifactDownloadUrl = targetArtifact?.archiveDownloadUrl.orEmpty(),
                    localArtifactPath = downloadedPath
                )
            )
        }

        _session.update {
            it.copy(
                isRunning = false,
                isRepairing = false,
                status = BuildStatus.SUCCESS,
                progress = 1f,
                artifactPath = downloadedPath,
                stepMessage = if (downloadedPath.isNotBlank()) "Build verified & artifact downloaded!" else "Build succeeded on GitHub Actions!"
            )
        }
    }

    private suspend fun finalizeFailedBuild(
        buildId: Long,
        logs: String,
        attempts: Int,
        detail: String,
        diagnosis: ErrorDiagnosis? = null
    ) {
        db.buildHistoryDao().getBuildById(buildId)?.let { row ->
            db.buildHistoryDao().updateBuild(
                row.copy(
                    status = BuildStatus.FAILED.name,
                    statusDetail = detail,
                    errorLogs = logs,
                    repairAttempts = attempts
                )
            )
        }
        _session.update {
            it.copy(
                isRunning = false,
                isRepairing = false,
                status = BuildStatus.FAILED,
                progress = 1f,
                currentLogs = logs,
                diagnosis = diagnosis ?: it.diagnosis,
                stepMessage = detail,
                errorMessage = detail
            )
        }
    }

    private fun applyPatchesWithBackup(
        projectDir: File,
        backupDir: File,
        patches: List<com.example.domain.model.AiFilePatch>
    ): List<FileChangeDiff> {
        val diffs = mutableListOf<FileChangeDiff>()
        for (patch in patches) {
            val liveFile = ProjectFileManager.resolveSafePath(projectDir, patch.path)
            val backupFile = ProjectFileManager.resolveSafePath(backupDir, patch.path)
            val before = if (liveFile.exists()) liveFile.readText() else ""
            if (liveFile.exists() && !backupFile.exists()) {
                backupFile.parentFile?.mkdirs()
                liveFile.copyTo(backupFile, overwrite = false)
            }
            liveFile.parentFile?.mkdirs()
            liveFile.writeText(patch.content)
            val diffLines = ProjectFileManager.computeDiff(before, patch.content)
            diffs += FileChangeDiff(
                relativePath = patch.path,
                beforeContent = before,
                afterContent = patch.content,
                diffLines = diffLines
            )
        }
        return diffs
    }

    private fun enqueueWorkManagerMonitor(buildId: Long) {
        val request = OneTimeWorkRequestBuilder<BuildMonitorWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(Data.Builder().putLong("build_history_id", buildId).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "mohasin_build_$buildId",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
