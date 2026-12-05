package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ImportedProjectEntity
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioCard
import com.example.ui.components.formatBytes
import com.example.ui.state.FileBrowserUiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberContainer
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioEmeraldContainer
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

@Composable
fun FilesScreen(
    activeProject: ImportedProjectEntity?,
    state: FileBrowserUiState,
    onImportClick: () -> Unit,
    onOpenDir: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onOpenFile: (String) -> Unit,
    onCloseFile: () -> Unit,
    onUpdateFileContent: (String) -> Unit,
    onSaveFile: () -> Unit,
    onCreateEntry: (String, Boolean) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onRestoreFile: (String) -> Unit,
    onRestoreWholeProject: () -> Unit,
    onSearchChange: (String, Boolean) -> Unit,
    onExportProjectZip: () -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    var showRestoreProjectDialog by remember { mutableStateOf(false) }
    var showModifiedOnly by remember { mutableStateOf(false) }

    if (activeProject == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.Center
        ) {
            EmptyWorkspaceCard(
                icon = Icons.Filled.Folder,
                title = "No Project Open",
                description = "Import an Android Gradle ZIP or HTML project to browse and edit source files.",
                actionLabel = "Import Project",
                onAction = onImportClick
            )
        }
        return
    }

    // Code Editor Sub-view
    if (state.openFilePath != null) {
        BackHandler { onCloseFile() }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            StudioCard(accentBorder = StudioCyan.copy(alpha = 0.4f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onCloseFile) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to files")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.openFilePath.substringAfterLast('/'),
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.openFilePath,
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (state.isDirty) {
                        StatusPill("Unsaved", StudioAmberContainer, StudioAmber)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onSaveFile,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_file_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Changes")
                    }
                    OutlinedButton(
                        onClick = { onRestoreFile(state.openFilePath) },
                        modifier = Modifier.testTag("restore_file_button")
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restore")
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Monospace Source Editor
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF070A10))
                    .padding(12.dp)
            ) {
                Text(
                    text = "${state.openFileContent.lines().size} lines  |  Backup preserved",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioTextMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                BasicTextField(
                    value = state.openFileContent,
                    onValueChange = onUpdateFileContent,
                    textStyle = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = StudioTextPrimary
                    ),
                    cursorBrush = SolidColor(StudioCyan),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("code_editor_input")
                )
            }
        }
        return
    }

    // Folder Browser + Search
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            StudioCard(accentBorder = StudioCyan.copy(alpha = 0.35f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeProject.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioTextPrimary
                        )
                        Text(
                            text = "/${state.currentDir}",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioCyan
                        )
                    }
                    StatusPill(
                        text = "${state.modifiedFiles.size} Modified",
                        containerColor = if (state.modifiedFiles.isEmpty()) StudioEmeraldContainer else StudioAmberContainer,
                        contentColor = if (state.modifiedFiles.isEmpty()) StudioEmerald else StudioAmber
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = { onSearchChange(it, state.isCodeSearchMode) },
                    placeholder = {
                        Text(if (state.isCodeSearchMode) "Search code across project..." else "Search files by name...")
                    },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("file_search_input")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !state.isCodeSearchMode && !showModifiedOnly,
                        onClick = {
                            showModifiedOnly = false
                            onSearchChange(state.searchQuery, false)
                        },
                        label = { Text("Files") }
                    )
                    FilterChip(
                        selected = state.isCodeSearchMode,
                        onClick = {
                            showModifiedOnly = false
                            onSearchChange(state.searchQuery, true)
                        },
                        label = { Text("Code Search") },
                        leadingIcon = { Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = showModifiedOnly,
                        onClick = { showModifiedOnly = !showModifiedOnly },
                        label = { Text("Modified (${state.modifiedFiles.size})") }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New")
                    }
                    OutlinedButton(
                        onClick = { showRestoreProjectDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Restore All")
                    }
                    OutlinedButton(
                        onClick = onExportProjectZip
                    ) {
                        Icon(Icons.Filled.Archive, contentDescription = "Export ZIP", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        if (state.currentDir.isNotBlank() && state.searchQuery.isBlank() && !showModifiedOnly) {
            item {
                StudioCard(onClick = onNavigateUp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Parent folder", tint = StudioCyan)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(".. (Parent Folder)", style = MaterialTheme.typography.titleSmall, color = StudioCyan)
                    }
                }
            }
        }

        when {
            showModifiedOnly -> {
                if (state.modifiedFiles.isEmpty()) {
                    item {
                        StudioCard {
                            Text(
                                "All files match the original imported backup.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = StudioTextSecondary
                            )
                        }
                    }
                } else {
                    items(state.modifiedFiles, key = { it }) { relPath ->
                        StudioCard(onClick = { onOpenFile(relPath) }, accentBorder = StudioAmber.copy(alpha = 0.5f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Description, contentDescription = null, tint = StudioAmber)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = relPath,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StudioTextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { onRestoreFile(relPath) }) {
                                    Text("Restore")
                                }
                            }
                        }
                    }
                }
            }

            state.searchQuery.isNotBlank() && state.isCodeSearchMode -> {
                items(state.codeSearchResults) { match ->
                    StudioCard(onClick = { onOpenFile(match.relativePath) }) {
                        Text(
                            text = "${match.relativePath}:${match.lineNumber}",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioCyan
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = match.previewLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            state.searchQuery.isNotBlank() -> {
                items(state.fileSearchResults, key = { it.relativePath }) { entry ->
                    StudioCard(onClick = { onOpenFile(entry.relativePath) }) {
                        Text(entry.name, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                        Text(entry.relativePath, style = MaterialTheme.typography.labelSmall, color = StudioCyan)
                    }
                }
            }

            else -> {
                items(state.entries, key = { it.relativePath }) { entry ->
                    StudioCard(
                        onClick = {
                            if (entry.isDirectory) onOpenDir(entry.relativePath)
                            else onOpenFile(entry.relativePath)
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.Description,
                                contentDescription = null,
                                tint = if (entry.isDirectory) StudioCyan else StudioTextSecondary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = StudioTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (entry.isDirectory) "${entry.childCount} items" else formatBytes(entry.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioTextSecondary
                                )
                            }
                            if (entry.isModified) {
                                StatusPill("Edited", StudioAmberContainer, StudioAmber)
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            IconButton(onClick = { deleteTarget = entry.relativePath }) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete ${entry.name}",
                                    tint = StudioTextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var isDir by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create File or Folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name (e.g. Helper.kt)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { isDir = !isDir }
                    ) {
                        Checkbox(checked = isDir, onCheckedChange = { isDir = it })
                        Text("Create as folder")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onCreateEntry(name, isDir)
                    showCreateDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Confirm Deletion") },
            text = { Text("Delete '$target' from workspace? (If it existed originally, you can restore it from backup.)") },
            confirmButton = {
                Button(onClick = {
                    onDeleteEntry(target)
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }

    if (showRestoreProjectDialog) {
        AlertDialog(
            onDismissRequest = { showRestoreProjectDialog = false },
            title = { Text("Restore Original Project?") },
            text = { Text("Reset all project files back to the pristine imported backup?") },
            confirmButton = {
                Button(onClick = {
                    onRestoreWholeProject()
                    showRestoreProjectDialog = false
                }) { Text("Restore Backup") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreProjectDialog = false }) { Text("Cancel") }
            }
        )
    }
}
