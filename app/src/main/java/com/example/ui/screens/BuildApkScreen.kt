package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.ImportedProjectEntity
import com.example.domain.model.AiEngine
import com.example.domain.model.BuildStatus
import com.example.domain.model.BuildType
import com.example.domain.model.ReadinessCheckItem
import com.example.domain.model.ReadinessSeverity
import com.example.domain.model.StudioPreferences
import com.example.ui.components.BuildStatusBadge
import com.example.ui.components.DiffViewerBlock
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.ReadinessDot
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioCard
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioViolet
import com.example.worker.ActiveBuildSession
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun BuildApkScreen(
    activeProject: ImportedProjectEntity?,
    selectedBuildType: BuildType,
    selectedJdk: String,
    pendingKeystoreName: String?,
    preferences: StudioPreferences,
    readinessChecks: List<ReadinessCheckItem>,
    buildSession: ActiveBuildSession,
    onSelectBuildType: (BuildType) -> Unit,
    onSelectJdk: (String) -> Unit,
    onAutoFixCheck: (String) -> Unit,
    onAutoFixAll: () -> Unit,
    onStartBuild: () -> Unit,
    onStopBuild: () -> Unit,
    onManualRepair: (Long, String) -> Unit,
    onToggleAutoRepair: (AiEngine, Boolean, Int) -> Unit,
    onPickKeystoreFile: () -> Unit,
    onSaveSigningConfig: (String, String, String) -> Unit,
    onGenerateKeystore: (String, String, String) -> Unit,
    onGetKeystoreBase64: suspend () -> String,
    onShareArtifact: (File) -> Unit,
    onLaunchLivePreview: (File) -> Unit,
    onImportClick: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onToastMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showSigningDialog by remember { mutableStateOf(false) }

    if (activeProject == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.Center
        ) {
            EmptyWorkspaceCard(
                icon = Icons.Filled.Build,
                title = "Cloud Build Studio",
                description = "Import an Android Gradle or HTML project first to compile Debug APK, Signed Release APK, or AAB via GitHub Actions.",
                actionLabel = "Import Project",
                onAction = onImportClick
            )
        }
        return
    }

    val blockingCount = readinessChecks.count { it.severity == ReadinessSeverity.RED }
    val hasAutoFixable = readinessChecks.any { it.canAutoFix && it.id != "signing" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Build Target & JDK & AI Engine Controls
        item {
            StudioCard(accentBorder = StudioCyan.copy(alpha = 0.45f)) {
                Text(
                    text = "Build Configuration — ${activeProject.name}",
                    style = MaterialTheme.typography.titleLarge,
                    color = StudioTextPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))

                Text("Build Target", style = MaterialTheme.typography.labelLarge, color = StudioTextSecondary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BuildType.entries.forEach { bType ->
                        FilterChip(
                            selected = selectedBuildType == bType,
                            onClick = { onSelectBuildType(bType) },
                            label = {
                                Text(
                                    text = when (bType) {
                                        BuildType.DEBUG_APK -> "Debug APK"
                                        BuildType.RELEASE_APK -> "Release APK"
                                        BuildType.RELEASE_AAB -> "Signed AAB"
                                    },
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Cloud Runner JDK", style = MaterialTheme.typography.labelLarge, color = StudioTextSecondary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Auto", "11", "17", "21").forEach { jdk ->
                        FilterChip(
                            selected = selectedJdk == jdk,
                            onClick = { onSelectJdk(jdk) },
                            label = {
                                Text(
                                    text = if (jdk == "Auto") "Auto JDK" else "JDK $jdk",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }

                if (selectedBuildType != BuildType.DEBUG_APK) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (preferences.keystoreFileName.isNotBlank()) {
                                    "Keystore: ${preferences.keystoreFileName} (${preferences.keystoreAlias})"
                                } else "Release Keystore Not Configured",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (preferences.keystoreFileName.isNotBlank()) StudioEmerald else StudioAmber
                            )
                            Text(
                                text = "Encrypted on device & auto-synced to GitHub Actions Secrets.",
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioTextMuted
                            )
                        }
                        OutlinedButton(
                            onClick = { showSigningDialog = true },
                            modifier = Modifier.testTag("configure_signing_button")
                        ) {
                            Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Signing")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AI Auto-Repair (${preferences.defaultAiEngine.displayName})",
                            style = MaterialTheme.typography.titleSmall,
                            color = StudioTextPrimary
                        )
                        Text(
                            text = "Max ${preferences.maxRetryLimit} autonomous fix & rebuild attempt(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    }
                    Switch(
                        checked = preferences.autoRepairEnabled,
                        onCheckedChange = { enabled ->
                            onToggleAutoRepair(
                                preferences.defaultAiEngine,
                                enabled,
                                preferences.maxRetryLimit
                            )
                        },
                        modifier = Modifier.testTag("auto_repair_switch")
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onStartBuild,
                        enabled = !buildSession.isRunning,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("start_cloud_build_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start Cloud Build")
                    }

                    if (buildSession.isRunning) {
                        Button(
                            onClick = onStopBuild,
                            colors = ButtonDefaults.buttonColors(containerColor = StudioCrimson),
                            modifier = Modifier.testTag("stop_build_repair_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Stop")
                        }
                    }
                }

                if (!preferences.hasGithubToken) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                        Text("Connect GitHub Access Token in Settings")
                    }
                }
            }
        }

        // Active Build / Repair Progress & Output
        item {
            StudioCard(
                accentBorder = when (buildSession.status) {
                    BuildStatus.SUCCESS -> StudioEmerald
                    BuildStatus.FAILED -> StudioCrimson
                    BuildStatus.REPAIRING -> StudioViolet
                    else -> StudioCyan.copy(alpha = 0.4f)
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cloud Pipeline Status",
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioTextPrimary
                    )
                    BuildStatusBadge(buildSession.status)
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = buildSession.stepMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary
                )

                if (buildSession.isRunning) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { buildSession.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (buildSession.githubRunUrl.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(buildSession.githubRunUrl))
                                )
                            }
                        }
                    ) {
                        Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("GitHub Run #${buildSession.githubRunId}")
                    }
                }

                if (buildSession.artifactPath.isNotBlank() && File(buildSession.artifactPath).exists()) {
                    val artifactFile = File(buildSession.artifactPath)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Artifact: ${artifactFile.name}",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioEmerald
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onShareArtifact(artifactFile) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("download_artifact_button")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export ${artifactFile.extension.uppercase()}")
                        }
                        if (artifactFile.extension.equals("apk", ignoreCase = true)) {
                            OutlinedButton(
                                onClick = { onLaunchLivePreview(artifactFile) },
                                modifier = Modifier.testTag("preview_built_apk_button")
                            ) {
                                Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Live Preview")
                            }
                        }
                    }
                }

                if (buildSession.status == BuildStatus.FAILED && buildSession.currentLogs.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            onManualRepair(buildSession.buildHistoryId, buildSession.currentLogs)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_ai_repair_button")
                    ) {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run Manual AI Repair (${preferences.defaultAiEngine.displayName})")
                    }
                }
            }
        }

        // Latest AI Repair Explanation & Diff
        if (buildSession.latestExplanation.isNotBlank()) {
            item {
                SectionHeader(title = "AI Repair Patch")
                Spacer(modifier = Modifier.height(6.dp))
                StudioCard(accentBorder = StudioViolet.copy(alpha = 0.5f)) {
                    Text(
                        text = buildSession.latestExplanation,
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextPrimary
                    )
                }
            }
            buildSession.latestDiffs.forEach { diff ->
                item(key = diff.relativePath) {
                    DiffViewerBlock(diff)
                }
            }
        }

        // Build Readiness Summary
        item {
            SectionHeader(
                title = "Pre-Build Readiness ($blockingCount blocking)",
                actionLabel = "Full Diagnostics",
                onAction = onOpenDiagnostics
            )
            Spacer(modifier = Modifier.height(6.dp))
            StudioCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (hasAutoFixable) {
                        OutlinedButton(
                            onClick = onAutoFixAll,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auto_fix_all_button")
                        ) {
                            Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Auto-Fix JDK, Wrapper & Gradle Issues")
                        }
                    }
                    readinessChecks.forEach { check ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ReadinessDot(check.severity)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(check.title, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                                Text(check.message, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                            }
                            if (check.canAutoFix) {
                                TextButton(
                                    onClick = {
                                        if (check.id == "signing") showSigningDialog = true
                                        else onAutoFixCheck(check.id)
                                    }
                                ) {
                                    Text("Fix")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Raw Failure Log Preview
        if (buildSession.currentLogs.isNotBlank()) {
            item {
                SectionHeader(title = "Build Error Logs")
                Spacer(modifier = Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF070A10))
                        .padding(12.dp)
                ) {
                    Text(
                        text = buildSession.currentLogs.takeLast(4500),
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextSecondary
                    )
                }
            }
        }
    }

    if (showSigningDialog) {
        var alias by remember(preferences.keystoreAlias) {
            mutableStateOf(preferences.keystoreAlias.ifBlank { "upload" })
        }
        var storePass by remember { mutableStateOf("") }
        var keyPass by remember { mutableStateOf("") }
        var generateMode by remember { mutableStateOf(preferences.keystoreFileName.isBlank() && pendingKeystoreName == null) }

        AlertDialog(
            onDismissRequest = { showSigningDialog = false },
            title = { Text("Release Signing Keystore") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = generateMode,
                            onClick = { generateMode = true },
                            label = { Text("Generate New") }
                        )
                        FilterChip(
                            selected = !generateMode,
                            onClick = { generateMode = false },
                            label = { Text("Import Existing") }
                        )
                    }

                    if (!generateMode) {
                        val displayKs = pendingKeystoreName ?: preferences.keystoreFileName.ifBlank { "None selected" }
                        Text(
                            text = "Keystore: $displayKs",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioCyan
                        )
                        OutlinedButton(onClick = onPickKeystoreFile, modifier = Modifier.fillMaxWidth()) {
                            Text("Select .jks / .p12 Keystore")
                        }
                    } else {
                        Text(
                            text = "Generates an RSA-2048 PKCS12 (.p12) keystore locally and encrypts it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    }

                    OutlinedTextField(
                        value = alias,
                        onValueChange = { alias = it },
                        label = { Text("Key Alias") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = storePass,
                        onValueChange = { storePass = it },
                        label = { Text("Keystore Password (min 6 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = keyPass,
                        onValueChange = { keyPass = it },
                        label = { Text("Key Password (min 6 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (preferences.keystoreFileName.isNotBlank()) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    val b64 = onGetKeystoreBase64()
                                    if (b64.isNotBlank()) {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("SIGNING_KEYSTORE_BASE64", b64))
                                        onToastMessage("Copied SIGNING_KEYSTORE_BASE64 to clipboard.")
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy Base64 Keystore")
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (generateMode) {
                        onGenerateKeystore(alias, storePass, keyPass)
                    } else {
                        onSaveSigningConfig(alias, storePass, keyPass)
                    }
                    showSigningDialog = false
                }) {
                    Text(if (generateMode) "Generate & Save" else "Save Encrypted")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSigningDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}
