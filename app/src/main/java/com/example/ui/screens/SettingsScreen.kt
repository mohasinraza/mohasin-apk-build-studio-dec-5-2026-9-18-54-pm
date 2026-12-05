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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.domain.model.AiEngine
import com.example.domain.model.BuildType
import com.example.domain.model.StudioPreferences
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioCard
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberContainer
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioEmeraldContainer
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    preferences: StudioPreferences,
    isVerifyingGithub: Boolean,
    onVerifyGithubToken: (String) -> Unit,
    onDisconnectGithub: () -> Unit,
    onSaveApiKeys: (String, String, String) -> Unit,
    onClearKey: (String) -> Unit,
    onSavePreferences: (AiEngine, Boolean, Int, BuildType, Boolean) -> Unit,
    onPickKeystore: () -> Unit,
    onSaveSigning: (String, String, String) -> Unit,
    onGenerateKeystore: (String, String, String) -> Unit,
    onClearSigning: () -> Unit
) {
    var githubTokenInput by remember { mutableStateOf("") }
    var geminiInput by remember { mutableStateOf("") }
    var groqInput by remember { mutableStateOf("") }
    var appetizeInput by remember { mutableStateOf("") }

    var selectedEngine by remember(preferences.defaultAiEngine) { mutableStateOf(preferences.defaultAiEngine) }
    var autoRepair by remember(preferences.autoRepairEnabled) { mutableStateOf(preferences.autoRepairEnabled) }
    var retrySlider by remember(preferences.maxRetryLimit) { mutableFloatStateOf(preferences.maxRetryLimit.toFloat()) }
    var defaultBuildType by remember(preferences.defaultBuildType) { mutableStateOf(preferences.defaultBuildType) }
    var privateRepos by remember(preferences.privateReposByDefault) { mutableStateOf(preferences.privateReposByDefault) }

    var keystoreAlias by remember(preferences.keystoreAlias) { mutableStateOf(preferences.keystoreAlias) }
    var storePass by remember { mutableStateOf("") }
    var keyPass by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // GitHub Connection
        item {
            SectionHeader(title = "GitHub Cloud Connection")
            Spacer(modifier = Modifier.height(6.dp))
            StudioCard(accentBorder = StudioCyan.copy(alpha = 0.4f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (preferences.hasGithubToken) "Connected: @${preferences.githubUsername}"
                        else "Not Connected",
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioTextPrimary
                    )
                    StatusPill(
                        text = if (preferences.hasGithubToken) "Encrypted" else "Required",
                        containerColor = if (preferences.hasGithubToken) StudioEmeraldContainer else StudioAmberContainer,
                        contentColor = if (preferences.hasGithubToken) StudioEmerald else StudioAmber
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Use a GitHub Personal Access Token with 'repo' and 'workflow' scopes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = githubTokenInput,
                    onValueChange = { githubTokenInput = it },
                    label = { Text(if (preferences.hasGithubToken) "Replace GitHub Token" else "GitHub Personal Access Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("github_token_input")
                )
                if (isVerifyingGithub) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (githubTokenInput.isNotBlank()) {
                                onVerifyGithubToken(githubTokenInput)
                                githubTokenInput = ""
                            }
                        },
                        enabled = !isVerifyingGithub && githubTokenInput.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("connect_github_button")
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Verify & Connect")
                    }
                    if (preferences.hasGithubToken) {
                        OutlinedButton(onClick = onDisconnectGithub) {
                            Text("Disconnect")
                        }
                    }
                }
            }
        }

        // AI & Appetize API Keys
        item {
            SectionHeader(title = "AI & Preview API Keys")
            Spacer(modifier = Modifier.height(6.dp))
            StudioCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Security, contentDescription = null, tint = StudioEmerald, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Keys are encrypted using Android Keystore AES-256-GCM.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Google Gemini API Key", style = MaterialTheme.typography.titleSmall)
                    if (preferences.hasGeminiKey) {
                        TextButton(onClick = { onClearKey("gemini") }) { Text("Clear") }
                    }
                }
                OutlinedTextField(
                    value = geminiInput,
                    onValueChange = { geminiInput = it },
                    placeholder = { Text(if (preferences.hasGeminiKey) "Saved (enter new key to replace)" else "AIza...") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gemini_key_input")
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Groq API Key", style = MaterialTheme.typography.titleSmall)
                    if (preferences.hasGroqKey) {
                        TextButton(onClick = { onClearKey("groq") }) { Text("Clear") }
                    }
                }
                OutlinedTextField(
                    value = groqInput,
                    onValueChange = { groqInput = it },
                    placeholder = { Text(if (preferences.hasGroqKey) "Saved (enter new key to replace)" else "gsk_...") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("groq_key_input")
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Appetize API Token", style = MaterialTheme.typography.titleSmall)
                    if (preferences.hasAppetizeToken) {
                        TextButton(onClick = { onClearKey("appetize") }) { Text("Clear") }
                    }
                }
                OutlinedTextField(
                    value = appetizeInput,
                    onValueChange = { appetizeInput = it },
                    placeholder = { Text(if (preferences.hasAppetizeToken) "Saved (enter new token to replace)" else "tok_...") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("appetize_token_input")
                )

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        onSaveApiKeys(geminiInput, groqInput, appetizeInput)
                        geminiInput = ""
                        groqInput = ""
                        appetizeInput = ""
                    },
                    enabled = geminiInput.isNotBlank() || groqInput.isNotBlank() || appetizeInput.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_api_keys_button")
                ) {
                    Text("Save Encrypted API Keys")
                }
            }
        }

        // AI Engine & Build Preferences
        item {
            SectionHeader(title = "Build & AI Preferences")
            Spacer(modifier = Modifier.height(6.dp))
            StudioCard {
                Text("Default AI Engine", style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiEngine.entries.forEach { engine ->
                        FilterChip(
                            selected = selectedEngine == engine,
                            onClick = { selectedEngine = engine },
                            label = { Text(engine.displayName) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Automatic AI Build Repair", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = autoRepair, onCheckedChange = { autoRepair = it })
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Max Build Repair Retries: ${retrySlider.roundToInt()}",
                    style = MaterialTheme.typography.titleSmall
                )
                Slider(
                    value = retrySlider,
                    onValueChange = { retrySlider = it },
                    valueRange = 1f..8f,
                    steps = 6
                )

                Spacer(modifier = Modifier.height(8.dp))
                Text("Default Build Output", style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BuildType.entries.forEach { bType ->
                        FilterChip(
                            selected = defaultBuildType == bType,
                            onClick = { defaultBuildType = bType },
                            label = { Text(bType.displayName.substringBefore(" (")) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Create Private GitHub Repos", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = privateRepos, onCheckedChange = { privateRepos = it })
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        onSavePreferences(
                            selectedEngine,
                            autoRepair,
                            retrySlider.roundToInt(),
                            defaultBuildType,
                            privateRepos
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_preferences_button")
                ) {
                    Text("Save Build Preferences")
                }
            }
        }

        // Release Signing Keystore
        item {
            SectionHeader(title = "Release Signing Keystore")
            Spacer(modifier = Modifier.height(6.dp))
            StudioCard {
                Text(
                    text = if (preferences.keystoreFileName.isNotBlank()) {
                        "Active Keystore: ${preferences.keystoreFileName}"
                    } else "No keystore imported",
                    style = MaterialTheme.typography.titleSmall,
                    color = StudioCyan
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = onPickKeystore, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import .jks / .p12 Keystore")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = keystoreAlias,
                    onValueChange = { keystoreAlias = it },
                    label = { Text("Key Alias") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = storePass,
                    onValueChange = { storePass = it },
                    label = { Text("Keystore Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = keyPass,
                    onValueChange = { keyPass = it },
                    label = { Text("Key Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            onSaveSigning(keystoreAlias, storePass, keyPass)
                            storePass = ""
                            keyPass = ""
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save Imported")
                    }
                    OutlinedButton(
                        onClick = {
                            onGenerateKeystore(keystoreAlias.ifBlank { "upload" }, storePass, keyPass)
                            storePass = ""
                            keyPass = ""
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Generate .p12")
                    }
                }
                if (preferences.keystoreFileName.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(onClick = onClearSigning, modifier = Modifier.fillMaxWidth()) {
                        Text("Remove Signing Keystore")
                    }
                }
            }
        }

        // Wipe All Secrets
        item {
            OutlinedButton(
                onClick = { onClearKey("all") },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = StudioCrimson),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Clear All Stored Credentials")
            }
        }
    }
}
