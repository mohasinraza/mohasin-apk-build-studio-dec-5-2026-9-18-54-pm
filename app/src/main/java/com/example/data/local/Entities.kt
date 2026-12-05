package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "imported_projects")
data class ImportedProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val packageId: String,
    val rootPath: String,
    val backupPath: String,
    val importType: String,
    val gradleVersion: String,
    val agpVersion: String,
    val kotlinVersion: String,
    val compileSdk: String,
    val minSdk: String,
    val targetSdk: String,
    val dependenciesJson: String,
    val modulesJson: String,
    val hasGradleBuild: Boolean,
    val hasGradleKts: Boolean,
    val hasManifest: Boolean,
    val hasGradleWrapper: Boolean,
    val fileCount: Int,
    val totalLines: Int,
    val sizeBytes: Long,
    val githubOwner: String = "",
    val githubRepo: String = "",
    val defaultBranch: String = "main",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "build_history")
data class BuildHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val projectName: String,
    val buildType: String,
    val buildDate: Long = System.currentTimeMillis(),
    val githubOwner: String,
    val githubRepo: String,
    val githubRunId: Long = 0L,
    val githubRunUrl: String = "",
    val status: String,
    val statusDetail: String = "",
    val errorLogs: String = "",
    val repairAttempts: Int = 0,
    val artifactId: Long = 0L,
    val artifactName: String = "",
    val artifactDownloadUrl: String = "",
    val localArtifactPath: String = "",
    val appetizePublicKey: String = "",
    val appetizePreviewUrl: String = ""
)

@Entity(tableName = "repair_history")
data class RepairHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val buildHistoryId: Long,
    val attemptNumber: Int,
    val aiEngine: String,
    val errorCategory: String,
    val rootCause: String,
    val explanation: String,
    val changedFilesJson: String,
    val diffsJson: String,
    val status: String,
    val createdAt: Long = System.currentTimeMillis()
)
