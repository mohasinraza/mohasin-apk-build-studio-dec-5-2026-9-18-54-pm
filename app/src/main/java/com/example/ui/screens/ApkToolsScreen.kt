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
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.domain.model.ApkInspectionInfo
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioCard
import com.example.ui.components.formatBytes
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberContainer
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioEmeraldContainer
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import java.io.File

@Composable
fun ApkToolsScreen(
    inspection: ApkInspectionInfo?,
    onImportApkClick: () -> Unit,
    onShareApk: (File) -> Unit,
    onSendToLivePreview: (File) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (inspection == null) {
            item {
                EmptyWorkspaceCard(
                    icon = Icons.Filled.Android,
                    title = "No APK Selected",
                    description = "Import an .apk file or complete a Cloud APK Build to inspect DEX structure, native ABIs, manifest strings, and signatures.",
                    actionLabel = "Import .APK File",
                    onAction = onImportApkClick
                )
            }
        } else {
            val file = File(inspection.filePath)
            item {
                StudioCard(accentBorder = StudioEmerald.copy(alpha = 0.45f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = inspection.fileName,
                                style = MaterialTheme.typography.titleLarge,
                                color = StudioTextPrimary
                            )
                            Text(
                                text = inspection.estimatedPackageId.ifBlank { "Package ID binary-encoded" },
                                style = MaterialTheme.typography.labelMedium,
                                color = StudioCyan
                            )
                        }
                        StatusPill(
                            text = if (inspection.isSigned) "Signed" else "Unsigned",
                            containerColor = if (inspection.isSigned) StudioEmeraldContainer else StudioAmberContainer,
                            contentColor = if (inspection.isSigned) StudioEmerald else StudioAmber
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Size: ${formatBytes(inspection.fileSizeBytes)}  •  Entries: ${inspection.entryCount}  •  DEX: ${inspection.dexCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Native ABIs: ${inspection.nativeAbis.joinToString().ifBlank { "Pure Dalvik/ART (Universal)" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Manifest: ${if (inspection.hasManifest) "Present" else "Missing"}  •  Resources: ${if (inspection.hasResourcesArsc) "Present" else "Missing"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary
                    )
                    if (inspection.signatureSchemes.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Signatures: ${inspection.signatureSchemes.joinToString()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioEmerald
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSendToLivePreview(file) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Appetize Preview")
                        }
                        OutlinedButton(onClick = { onShareApk(file) }) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Export")
                        }
                    }
                }
            }

            if (inspection.extractedStringsHint.isNotEmpty()) {
                item {
                    SectionHeader(title = "Manifest & Binary Hints")
                }
                items(inspection.extractedStringsHint) { hint ->
                    StudioCard {
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextSecondary
                        )
                    }
                }
            }
        }
    }
}
