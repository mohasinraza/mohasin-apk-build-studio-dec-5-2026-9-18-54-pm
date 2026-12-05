package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.local.BuildHistoryEntity
import com.example.domain.model.BuildStatus
import com.example.domain.model.BuildType
import com.example.ui.components.BuildStatusBadge
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.StudioCard
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import java.io.File

@Composable
fun BuildHistoryScreen(
    builds: List<BuildHistoryEntity>,
    onShareArtifact: (File) -> Unit,
    onLaunchPreview: (File) -> Unit,
    onManualRepair: (Long, String) -> Unit
) {
    val context = LocalContext.current
    var expandedLogId by remember { mutableStateOf<Long?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (builds.isEmpty()) {
            item {
                EmptyWorkspaceCard(
                    icon = Icons.Filled.History,
                    title = "No Cloud Builds Yet",
                    description = "Trigger your first Debug APK, Signed Release APK, or AAB build in the Build APK tab."
                )
            }
        } else {
            items(builds, key = { it.id }) { build ->
                val status = runCatching { BuildStatus.valueOf(build.status) }.getOrDefault(BuildStatus.IDLE)
                val bType = runCatching { BuildType.valueOf(build.buildType) }.getOrDefault(BuildType.DEBUG_APK)
                val artifactFile = build.localArtifactPath.takeIf { it.isNotBlank() }?.let { File(it) }
                val hasArtifact = artifactFile != null && artifactFile.exists()

                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = build.projectName,
                                style = MaterialTheme.typography.titleMedium,
                                color = StudioTextPrimary
                            )
                            Text(
                                text = "${bType.displayName}  •  ${formatTimestamp(build.buildDate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioTextSecondary
                            )
                        }
                        BuildStatusBadge(status)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Run #${if (build.githubRunId > 0) build.githubRunId else "—"}  •  AI Repairs: ${build.repairAttempts}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioCyan
                    )

                    if (build.statusDetail.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = build.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (hasArtifact && artifactFile != null) {
                            Button(
                                onClick = { onShareArtifact(artifactFile) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Export")
                            }
                            if (artifactFile.extension.equals("apk", ignoreCase = true)) {
                                OutlinedButton(onClick = { onLaunchPreview(artifactFile) }) {
                                    Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Preview")
                                }
                            }
                        }

                        if (build.githubRunUrl.isNotBlank()) {
                            OutlinedButton(onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(build.githubRunUrl))
                                    )
                                }
                            }) {
                                Icon(Icons.Filled.OpenInBrowser, contentDescription = "View on GitHub", modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    if (build.errorLogs.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(onClick = {
                                expandedLogId = if (expandedLogId == build.id) null else build.id
                            }) {
                                Text(if (expandedLogId == build.id) "Hide Error Logs" else "View Error Logs")
                            }
                            if (status == BuildStatus.FAILED) {
                                TextButton(onClick = { onManualRepair(build.id, build.errorLogs) }) {
                                    Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("AI Repair")
                                }
                            }
                        }

                        if (expandedLogId == build.id) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF070A10))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = build.errorLogs.takeLast(3500),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioTextSecondary
                                )
                            }
                        }
                    }

                    if (build.appetizePreviewUrl.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Appetize Key: ${build.appetizePublicKey}",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioEmerald
                        )
                    }
                }
            }
        }
    }
}
