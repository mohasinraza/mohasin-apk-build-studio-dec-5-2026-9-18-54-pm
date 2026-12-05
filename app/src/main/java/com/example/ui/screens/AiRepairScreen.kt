package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.local.BuildHistoryEntity
import com.example.data.local.ImportedProjectEntity
import com.example.data.local.RepairHistoryEntity
import com.example.domain.model.AiEngine
import com.example.domain.model.FileChangeDiff
import com.example.domain.model.RepairStatus
import com.example.domain.model.StudioPreferences
import com.example.ui.components.DiffViewerBlock
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioCard
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberContainer
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCrimsonContainer
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioEmeraldContainer
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioViolet
import com.example.ui.theme.StudioVioletContainer
import com.example.worker.ActiveBuildSession

@Composable
fun AiRepairScreen(
    activeProject: ImportedProjectEntity?,
    preferences: StudioPreferences,
    buildSession: ActiveBuildSession,
    latestFailedBuild: BuildHistoryEntity?,
    repairHistory: List<RepairHistoryEntity>,
    parseStringList: (String) -> List<String>,
    parseDiffList: (String) -> List<FileChangeDiff>,
    onSelectAiEngine: (AiEngine, Boolean, Int) -> Unit,
    onTriggerManualRepair: (Long, String) -> Unit,
    onStopRepair: () -> Unit,
    onOpenSettings: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            StudioCard(accentBorder = StudioViolet.copy(alpha = 0.5f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "AI Build Error Repair Engine",
                        style = MaterialTheme.typography.titleLarge,
                        color = StudioTextPrimary
                    )
                    StatusPill(
                        text = if (buildSession.isRepairing) "Repairing" else "Standby",
                        containerColor = if (buildSession.isRepairing) StudioVioletContainer else StudioEmeraldContainer,
                        contentColor = if (buildSession.isRepairing) StudioViolet else StudioEmerald
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Active AI Provider", style = MaterialTheme.typography.labelLarge, color = StudioTextSecondary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiEngine.entries.forEach { engine ->
                        FilterChip(
                            selected = preferences.defaultAiEngine == engine,
                            onClick = {
                                onSelectAiEngine(engine, preferences.autoRepairEnabled, preferences.maxRetryLimit)
                            },
                            label = { Text("${engine.displayName} (${engine.modelLabel})") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-repair on build failure (max ${preferences.maxRetryLimit} retries)", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = preferences.autoRepairEnabled,
                        onCheckedChange = {
                            onSelectAiEngine(preferences.defaultAiEngine, it, preferences.maxRetryLimit)
                        }
                    )
                }

                if (buildSession.isRunning) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(buildSession.stepMessage, style = MaterialTheme.typography.bodySmall, color = StudioCyan)
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { buildSession.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onStopRepair,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioCrimson),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop Repair Loop")
                    }
                } else if (activeProject != null && latestFailedBuild != null && latestFailedBuild.errorLogs.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { onTriggerManualRepair(latestFailedBuild.id, latestFailedBuild.errorLogs) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Repair Latest Failed Build (#${latestFailedBuild.githubRunId})")
                    }
                }

                val activeKeyReady = if (preferences.defaultAiEngine == AiEngine.GEMINI) {
                    preferences.hasGeminiKey
                } else preferences.hasGroqKey

                if (!activeKeyReady) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                        Text("Configure ${preferences.defaultAiEngine.displayName} API Key in Settings")
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Repair History (${repairHistory.size})")
        }

        if (repairHistory.isEmpty()) {
            item {
                EmptyWorkspaceCard(
                    icon = Icons.Filled.AutoFixHigh,
                    title = "No AI Repairs Recorded",
                    description = "When a cloud build fails, the AI Engine diagnoses Gradle, Kotlin, Java, Manifest, or XML errors, patches files with backups preserved, and verifies the fix with a rebuild."
                )
            }
        } else {
            items(repairHistory, key = { it.id }) { repair ->
                val status = runCatching { RepairStatus.valueOf(repair.status) }.getOrDefault(RepairStatus.APPLIED)
                val (bg, fg) = when (status) {
                    RepairStatus.VERIFIED_FIXED -> StudioEmeraldContainer to StudioEmerald
                    RepairStatus.STILL_FAILING -> StudioCrimsonContainer to StudioCrimson
                    RepairStatus.APPLIED -> StudioVioletContainer to StudioViolet
                    RepairStatus.ROLLED_BACK, RepairStatus.STOPPED -> StudioAmberContainer to StudioAmber
                }
                val changedFiles = parseStringList(repair.changedFilesJson)
                val diffs = parseDiffList(repair.diffsJson)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioCard(accentBorder = fg.copy(alpha = 0.4f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Attempt #${repair.attemptNumber} • ${repair.aiEngine}",
                                style = MaterialTheme.typography.titleMedium,
                                color = StudioTextPrimary
                            )
                            StatusPill(status.label, bg, fg)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${repair.errorCategory} • ${formatTimestamp(repair.createdAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioCyan
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Root Cause: ${repair.rootCause}",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = repair.explanation,
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                        if (changedFiles.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Changed: ${changedFiles.joinToString()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioEmerald
                            )
                        }
                    }

                    diffs.forEach { diff ->
                        DiffViewerBlock(diff)
                    }
                }
            }
        }
    }
}
