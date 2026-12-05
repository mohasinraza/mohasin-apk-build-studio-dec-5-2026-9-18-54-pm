package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.domain.model.LivePreviewSession
import com.example.domain.model.StudioPreferences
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
import java.io.File

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LivePreviewScreen(
    livePreview: LivePreviewSession,
    preferences: StudioPreferences,
    availableApk: File?,
    onUploadLatestApk: () -> Unit,
    onPickApkToImport: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    var showEmbeddedSession by remember(livePreview.previewUrl) {
        mutableStateOf(livePreview.previewUrl.isNotBlank())
    }
    var webViewError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            StudioCard(accentBorder = StudioEmerald.copy(alpha = 0.45f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.PhoneAndroid,
                            contentDescription = "Appetize Live Preview",
                            tint = StudioEmerald,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Appetize Live Preview",
                                style = MaterialTheme.typography.titleLarge,
                                color = StudioTextPrimary
                            )
                            Text(
                                text = livePreview.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioTextSecondary
                            )
                        }
                    }
                    StatusPill(
                        text = if (preferences.hasAppetizeToken) "Token Ready" else "Token Missing",
                        containerColor = if (preferences.hasAppetizeToken) StudioEmeraldContainer else StudioAmberContainer,
                        contentColor = if (preferences.hasAppetizeToken) StudioEmerald else StudioAmber
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (availableApk != null) {
                    Text(
                        text = "Ready APK: ${availableApk.name}",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioCyan
                    )
                } else {
                    Text(
                        text = "No APK detected yet. Build an APK in Cloud Build Studio or import an .apk file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary
                    )
                }

                if (livePreview.isUploading) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                val activeError = livePreview.errorMessage ?: webViewError
                if (!activeError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    StudioCard(accentBorder = StudioCrimson) {
                        Text(
                            text = "Preview Error",
                            style = MaterialTheme.typography.titleSmall,
                            color = StudioCrimson
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = activeError,
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onUploadLatestApk,
                        enabled = !livePreview.isUploading && availableApk != null && preferences.hasAppetizeToken,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("upload_appetize_button")
                    ) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Upload & Launch")
                    }

                    OutlinedButton(
                        onClick = onPickApkToImport,
                        modifier = Modifier.testTag("pick_apk_preview_button")
                    ) {
                        Text("Import APK")
                    }
                }

                if (!preferences.hasAppetizeToken) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Appetize API Token in Settings")
                    }
                }
            }
        }

        if (livePreview.previewUrl.isNotBlank()) {
            item {
                StudioCard(accentBorder = StudioCyan.copy(alpha = 0.45f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Session: ${livePreview.publicKey}",
                                style = MaterialTheme.typography.titleSmall,
                                color = StudioTextPrimary
                            )
                            Text(
                                text = livePreview.apkName,
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioCyan
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { showEmbeddedSession = !showEmbeddedSession }
                            ) {
                                Text(if (showEmbeddedSession) "Hide" else "Open")
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(livePreview.previewUrl))
                                        )
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.OpenInBrowser, contentDescription = "Open in browser", modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    if (showEmbeddedSession) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(540.dp)
                                .clip(RoundedCornerShape(14.dp))
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        webViewClient = object : WebViewClient() {
                                            override fun onReceivedError(
                                                view: WebView?,
                                                request: WebResourceRequest?,
                                                error: WebResourceError?
                                            ) {
                                                if (request?.isForMainFrame == true) {
                                                    webViewError = "WebView error: ${error?.description}"
                                                }
                                            }
                                        }
                                        loadUrl(livePreview.previewUrl)
                                    }
                                },
                                update = { webView ->
                                    if (webView.url != livePreview.previewUrl) {
                                        webView.loadUrl(livePreview.previewUrl)
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }
}
