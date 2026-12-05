package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.BuildHistoryEntity
import com.example.data.local.ImportedProjectEntity
import com.example.domain.model.ReadinessCheckItem
import com.example.domain.model.ReadinessSeverity
import com.example.domain.model.StudioPreferences
import com.example.ui.components.DashboardModuleCard
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioCard
import com.example.ui.components.formatBytes
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberContainer
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCrimsonContainer
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioCyanContainer
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioEmeraldContainer
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioViolet
import com.example.worker.ActiveBuildSession

@Composable
fun OverviewScreen(
    activeProject: ImportedProjectEntity?,
    allProjects: List<ImportedProjectEntity>,
    preferences: StudioPreferences,
    readinessChecks: List<ReadinessCheckItem>,
    buildHistory: List<BuildHistoryEntity>,
    buildSession: ActiveBuildSession,
    isImporting: Boolean,
    parseStringList: (String) -> List<String>,
    onImportClick: () -> Unit,
    onSelectProject: (Long) -> Unit,
    onDeleteProject: (ImportedProjectEntity) -> Unit,
    onOpenApkTools: () -> Unit,
    onOpenCloudBuild: () -> Unit,
    onOpenAiEngine: () -> Unit,
    onOpenLivePreview: () -> Unit,
    onOpenBuildHistory: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var projectToDelete by remember { mutableStateOf<ImportedProjectEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Studio Hero Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .height(176.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_studio_banner_1796480463527),
                    contentDescription = "Mohasin APK Build Studio banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    StudioObsidian.copy(alpha = 0.35f),
                                    StudioObsidian.copy(alpha = 0.92f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = if (preferences.hasGithubToken) {
                                "GITHUB: @${preferences.githubUsername.ifBlank { "connected" }}"
                            } else "GITHUB: NOT CONNECTED",
                            containerColor = if (preferences.hasGithubToken) StudioEmeraldContainer else StudioAmberContainer,
                            contentColor = if (preferences.hasGithubToken) StudioEmerald else StudioAmber
                        )
                        StatusPill(
                            text = "AI: ${preferences.defaultAiEngine.displayName}",
                            containerColor = StudioCyanContainer,
                            contentColor = StudioCyan
                        )
                    }

                    Column {
                        Text(
                            text = "MOHASIN APK BUILD STUDIO",
                            style = MaterialTheme.typography.headlineMedium,
                            color = StudioTextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Remote GitHub Actions compiler, autonomous AI error repair, and live APK preview.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    }
                }
            }
        }

        if (isImporting) {
            item {
                StudioCard(accentBorder = StudioCyan.copy(alpha = 0.6f)) {
                    Text(
                        text = "Extracting & analyzing project archive...",
                        style = MaterialTheme.typography.titleSmall,
                        color = StudioCyan
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // Workspace switcher when multiple projects exist
        if (allProjects.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Workspaces (${allProjects.size})",
                    actionLabel = "+ Import",
                    onAction = onImportClick
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(allProjects, key = { it.id }) { proj ->
                        val selected = proj.id == activeProject?.id
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectProject(proj.id) },
                            label = {
                                Text(
                                    text = proj.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete workspace",
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { projectToDelete = proj }
                                )
                            }
                        )
                    }
                }
            }
        }

        // Active Project Telemetry Card
        item {
            if (activeProject == null) {
                EmptyWorkspaceCard(
                    icon = Icons.Filled.FolderZip,
                    title = "No Project Loaded",
                    description = "Import an Android Gradle ZIP, APK, HTML app, or project archive using Storage Access Framework.",
                    actionLabel = "Import Project (.zip / .apk / .html)",
                    testTag = "empty_import_project_button",
                    onAction = onImportClick
                )
            } else {
                val deps = remember(activeProject.dependenciesJson) {
                    parseStringList(activeProject.dependenciesJson)
                }
                val redCount = readinessChecks.count { it.severity == ReadinessSeverity.RED }
                val yellowCount = readinessChecks.count { it.severity == ReadinessSeverity.YELLOW }
                val greenCount = readinessChecks.count { it.severity == ReadinessSeverity.GREEN }

                StudioCard(accentBorder = StudioCyan.copy(alpha = 0.45f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeProject.name,
                                style = MaterialTheme.typography.headlineSmall,
                                color = StudioTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = activeProject.packageId,
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioCyan
                            )
                        }
                        StatusPill(
                            text = activeProject.importType.replace('_', ' '),
                            containerColor = StudioCyanContainer,
                            contentColor = StudioCyan
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Stats Grid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryStat("Files", "${activeProject.fileCount}", Modifier.weight(1f))
                        TelemetryStat("Code Lines", "${activeProject.totalLines}", Modifier.weight(1f))
                        TelemetryStat("Size", formatBytes(activeProject.sizeBytes), Modifier.weight(1f))
                        TelemetryStat("Deps", "${deps.size}", Modifier.weight(1f))
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryStat("Gradle", activeProject.gradleVersion, Modifier.weight(1f))
                        TelemetryStat("Kotlin", activeProject.kotlinVersion, Modifier.weight(1f))
                        TelemetryStat(
                            "SDK",
                            "min ${activeProject.minSdk} / ${activeProject.compileSdk}",
                            Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill("$greenCount Ready", StudioEmeraldContainer, StudioEmerald)
                        if (yellowCount > 0) StatusPill("$yellowCount Warn", StudioAmberContainer, StudioAmber)
                        if (redCount > 0) StatusPill("$redCount Blocking", StudioCrimsonContainer, StudioCrimson)
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(onClick = onOpenDiagnostics) {
                            Text("Details")
                        }
                    }

                    if (!preferences.hasGithubToken) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Configure GitHub & AI Keys in Settings")
                        }
                    }
                }
            }
        }

        // Main Dashboard Cards (7 required cards)
        item {
            SectionHeader(title = "Studio Modules")
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DashboardModuleCard(
                        title = "Import Project",
                        subtitle = "ZIP, Gradle, APK & HTML via SAF",
                        badge = "${allProjects.size} Saved",
                        icon = Icons.Filled.CloudUpload,
                        accent = StudioCyan,
                        testTag = "card_import_project",
                        onClick = onImportClick,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardModuleCard(
                        title = "APK Tools",
                        subtitle = "Inspect DEX, ABIs, manifest & signing",
                        badge = "Inspector",
                        icon = Icons.Filled.Android,
                        accent = StudioEmerald,
                        testTag = "card_apk_tools",
                        onClick = onOpenApkTools,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DashboardModuleCard(
                        title = "Cloud Build Studio",
                        subtitle = "GitHub Actions APK & AAB pipeline",
                        badge = if (buildSession.isRunning) "Building" else "Remote",
                        icon = Icons.Filled.RocketLaunch,
                        accent = StudioCyan,
                        testTag = "card_cloud_build_studio",
                        onClick = onOpenCloudBuild,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardModuleCard(
                        title = "AI Engine",
                        subtitle = "Gemini & Groq auto-fix build loop",
                        badge = preferences.defaultAiEngine.name,
                        icon = Icons.Filled.AutoFixHigh,
                        accent = StudioViolet,
                        testTag = "card_ai_engine",
                        onClick = onOpenAiEngine,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DashboardModuleCard(
                        title = "Live Preview",
                        subtitle = "Appetize interactive cloud device",
                        badge = if (preferences.hasAppetizeToken) "Ready" else "Setup",
                        icon = Icons.Filled.PhoneAndroid,
                        accent = StudioEmerald,
                        testTag = "card_live_preview",
                        onClick = onOpenLivePreview,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardModuleCard(
                        title = "Build History",
                        subtitle = "Past runs, logs & artifact downloads",
                        badge = "${buildHistory.size} Runs",
                        icon = Icons.Filled.History,
                        accent = StudioAmber,
                        testTag = "card_build_history",
                        onClick = onOpenBuildHistory,
                        modifier = Modifier.weight(1f)
                    )
                }

                DashboardModuleCard(
                    title = "Build Diagnostics",
                    subtitle = "9-point readiness check: Gradle, Wrapper, Manifest, Namespace, SDK & Signing",
                    badge = if (readinessChecks.isEmpty()) "Idle"
                    else "${readinessChecks.count { it.severity == ReadinessSeverity.GREEN }}/${readinessChecks.size} Pass",
                    icon = Icons.Filled.BugReport,
                    accent = if (readinessChecks.any { it.severity == ReadinessSeverity.RED }) StudioCrimson else StudioEmerald,
                    testTag = "card_build_diagnostics",
                    onClick = onOpenDiagnostics
                )
            }
        }
    }

    projectToDelete?.let { proj ->
        AlertDialog(
            onDismissRequest = { projectToDelete = null },
            title = { Text("Delete Workspace?") },
            text = {
                Text("Remove '${proj.name}' and its local backup from Mohasin APK Build Studio? Your original imported archive on device storage is untouched.")
            },
            confirmButton = {
                Button(onClick = {
                    onDeleteProject(proj)
                    projectToDelete = null
                }) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { projectToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TelemetryStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0E1422))
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = StudioTextSecondary,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = StudioTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
