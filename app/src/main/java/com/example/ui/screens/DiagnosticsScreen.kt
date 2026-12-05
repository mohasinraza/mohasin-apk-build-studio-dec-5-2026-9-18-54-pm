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
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.local.ImportedProjectEntity
import com.example.domain.model.ReadinessCheckItem
import com.example.domain.model.ReadinessSeverity
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.ReadinessDot
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioCard
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberContainer
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCrimsonContainer
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioEmeraldContainer
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

@Composable
fun DiagnosticsScreen(
    activeProject: ImportedProjectEntity?,
    checks: List<ReadinessCheckItem>,
    parseStringList: (String) -> List<String>,
    onRefreshChecks: () -> Unit,
    onAutoFixCheck: (String) -> Unit,
    onAutoFixAll: () -> Unit,
    onOpenBuildTab: () -> Unit,
    onImportClick: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (activeProject == null) {
            item {
                EmptyWorkspaceCard(
                    icon = Icons.Filled.BugReport,
                    title = "No Project Selected",
                    description = "Import an Android project to run Gradle, JDK, Manifest, Namespace, SDK, Dependency, and Signing readiness checks.",
                    actionLabel = "Import Project",
                    onAction = onImportClick
                )
            }
        } else {
            val green = checks.count { it.severity == ReadinessSeverity.GREEN }
            val yellow = checks.count { it.severity == ReadinessSeverity.YELLOW }
            val red = checks.count { it.severity == ReadinessSeverity.RED }
            val hasAutoFix = checks.any { it.canAutoFix && it.id != "signing" }

            item {
                StudioCard(accentBorder = StudioCyan.copy(alpha = 0.4f)) {
                    Text(
                        text = "Build Readiness — ${activeProject.name}",
                        style = MaterialTheme.typography.titleLarge,
                        color = StudioTextPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill("$green Passing", StudioEmeraldContainer, StudioEmerald)
                        StatusPill("$yellow Warnings", StudioAmberContainer, StudioAmber)
                        StatusPill("$red Failures", StudioCrimsonContainer, StudioCrimson)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = onRefreshChecks, modifier = Modifier.weight(1f)) {
                            Text("Re-run Checks")
                        }
                        if (hasAutoFix) {
                            Button(onClick = onAutoFixAll, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Auto-Fix All")
                            }
                        }
                    }
                }
            }

            items(checks, key = { it.id }) { check ->
                val border = when (check.severity) {
                    ReadinessSeverity.GREEN -> StudioEmerald.copy(alpha = 0.35f)
                    ReadinessSeverity.YELLOW -> StudioAmber.copy(alpha = 0.45f)
                    ReadinessSeverity.RED -> StudioCrimson.copy(alpha = 0.6f)
                }
                StudioCard(accentBorder = border) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ReadinessDot(check.severity)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(check.title, style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(check.message, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                    if (!check.fixHint.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Recommendation: ${check.fixHint}",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioCyan
                        )
                    }
                    if (check.canAutoFix) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                if (check.id == "signing") onOpenBuildTab()
                                else onAutoFixCheck(check.id)
                            }
                        ) {
                            Text(if (check.id == "signing") "Configure Keystore" else "Auto-Fix ${check.title}")
                        }
                    }
                }
            }

            item {
                val deps = remember(activeProject.dependenciesJson) {
                    parseStringList(activeProject.dependenciesJson)
                }
                SectionHeader(title = "Detected Dependencies (${deps.size})")
                Spacer(modifier = Modifier.height(6.dp))
                StudioCard {
                    if (deps.isEmpty()) {
                        Text(
                            "No external dependencies detected in Gradle files.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            deps.forEach { dep ->
                                Text(
                                    text = "• $dep",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioTextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
