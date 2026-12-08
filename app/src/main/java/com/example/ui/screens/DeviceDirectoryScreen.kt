package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DeviceDirectoryNode
import com.example.model.FileEntry
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.model.ViewLayoutMode
import com.example.model.formatDateShort
import com.example.ui.DeviceBrowserUiState
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.CreateTextFileDialog
import com.example.ui.components.FileEntryDetailsSheet
import com.example.ui.components.FileEntryGridTile
import com.example.ui.components.FileEntryListTile
import com.example.ui.components.FileTileAction
import com.example.ui.components.TextPromptDialog
import com.example.ui.theme.JetBrainsMonoFamily
import java.io.File

private sealed class BrowserDialog {
    data object NewFolder : BrowserDialog()
    data object NewTextFile : BrowserDialog()
    data class RenameDir(val dir: DeviceDirectoryNode) : BrowserDialog()
    data class RenameFile(val entry: FileEntry) : BrowserDialog()
    data class DeleteDir(val dir: DeviceDirectoryNode) : BrowserDialog()
    data class DeleteFiles(val entries: List<FileEntry>) : BrowserDialog()
    data class PickTargetFolder(val entries: List<FileEntry>, val copyMode: Boolean) : BrowserDialog()
}

@Composable
fun DeviceDirectoryScreen(
    state: DeviceBrowserUiState,
    loadThumbnail: suspend (FileEntry) -> Bitmap?,
    onNavigateTo: (String) -> Unit,
    onNavigateUp: () -> Boolean,
    onRefresh: () -> Unit,
    onToggleShowHidden: () -> Unit,
    onUpdateSort: (SortField, SortDirection) -> Unit,
    onCreateFolder: (String) -> Unit,
    onCreateTextFile: (String, String) -> Unit,
    onRenameDirectory: (DeviceDirectoryNode, String) -> Unit,
    onDeleteDirectory: (DeviceDirectoryNode) -> Unit,
    onOpenFile: (FileEntry) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRenameFile: (FileEntry, String) -> Unit,
    onCopyFiles: (List<FileEntry>, String) -> Unit,
    onMoveFiles: (List<FileEntry>, String) -> Unit,
    onDeleteFiles: (List<FileEntry>) -> Unit,
    onShareFiles: (List<FileEntry>) -> Unit,
    onComputeSha256: suspend (FileEntry) -> String?,
    listPickerSubdirectories: suspend (String) -> List<DeviceDirectoryNode>,
    onClose: () -> Unit
) {
    var layoutMode by remember { mutableStateOf(ViewLayoutMode.LIST) }
    var searching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dialog by remember { mutableStateOf<BrowserDialog?>(null) }
    var detailsEntry by remember { mutableStateOf<FileEntry?>(null) }

    val inSelection = selectedIds.isNotEmpty()
    val filteredDirs = remember(state.directories, searchQuery) {
        if (searchQuery.isBlank()) state.directories
        else state.directories.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }
    val filteredFiles = remember(state.files, searchQuery) {
        if (searchQuery.isBlank()) state.files
        else state.files.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }
    val selectedEntries = remember(state.files, selectedIds) {
        state.files.filter { it.id in selectedIds }
    }

    BackHandler {
        when {
            inSelection -> selectedIds = emptySet()
            searching -> {
                searching = false
                searchQuery = ""
            }
            onNavigateUp() -> Unit
            else -> onClose()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (inSelection) selectedIds = emptySet()
                    else if (!onNavigateUp()) onClose()
                },
                modifier = Modifier.testTag("device_browser_back")
            ) {
                Icon(
                    imageVector = if (inSelection) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = if (inSelection) "Clear selection" else "Back"
                )
            }

            if (searching && !inSelection) {
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { inner ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Filter current folder",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                Column(modifier = Modifier.weight(1f)) {
                    val dirTitle = File(state.currentPath).name.ifBlank { "Device storage" }
                    Text(
                        text = if (inSelection) "${selectedIds.size} selected" else dirTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${filteredDirs.size} folders · ${filteredFiles.size} files",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            if (inSelection) {
                IconButton(onClick = { onShareFiles(selectedEntries) }) {
                    Icon(Icons.Filled.Share, contentDescription = "Share")
                }
                IconButton(onClick = { dialog = BrowserDialog.PickTargetFolder(selectedEntries, copyMode = true) }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy to")
                }
                IconButton(onClick = { dialog = BrowserDialog.PickTargetFolder(selectedEntries, copyMode = false) }) {
                    Icon(Icons.Filled.DriveFileMove, contentDescription = "Move to")
                }
                IconButton(onClick = { dialog = BrowserDialog.DeleteFiles(selectedEntries) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                }
            } else {
                IconButton(
                    onClick = {
                        searching = !searching
                        if (!searching) searchQuery = ""
                    },
                    modifier = Modifier.testTag("device_browser_search")
                ) {
                    Icon(
                        imageVector = if (searching) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = "Search folder"
                    )
                }
                IconButton(
                    onClick = { dialog = BrowserDialog.NewFolder },
                    modifier = Modifier.testTag("device_browser_new_folder")
                ) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = "New folder")
                }
                IconButton(onClick = { dialog = BrowserDialog.NewTextFile }) {
                    Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = "New text file")
                }
                IconButton(
                    onClick = {
                        layoutMode = if (layoutMode == ViewLayoutMode.LIST) ViewLayoutMode.GRID else ViewLayoutMode.LIST
                    },
                    modifier = Modifier.testTag("device_browser_layout")
                ) {
                    Icon(
                        imageVector = if (layoutMode == ViewLayoutMode.LIST) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList,
                        contentDescription = "Toggle layout"
                    )
                }
                Box {
                    IconButton(onClick = { sortMenuOpen = true }, modifier = Modifier.testTag("device_browser_sort")) {
                        Icon(Icons.Filled.SwapVert, contentDescription = "Sort")
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        SortField.entries.forEach { field ->
                            val active = state.sortField == field
                            DropdownMenuItem(
                                text = {
                                    val arrow = if (active) {
                                        if (state.sortDirection == SortDirection.ASC) " (Asc)" else " (Desc)"
                                    } else ""
                                    Text(
                                        text = "${field.label}$arrow",
                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    sortMenuOpen = false
                                    val nextDir = if (active) {
                                        if (state.sortDirection == SortDirection.ASC) SortDirection.DESC else SortDirection.ASC
                                    } else {
                                        if (field == SortField.SIZE || field == SortField.DATE_MODIFIED) SortDirection.DESC else SortDirection.ASC
                                    }
                                    onUpdateSort(field, nextDir)
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = onToggleShowHidden) {
                    Icon(
                        imageVector = if (state.showHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = "Toggle hidden files"
                    )
                }
                IconButton(onClick = onRefresh, modifier = Modifier.testTag("device_browser_refresh")) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                }
            }
        }

        if (state.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        // Storage Volume Roots switcher (if external SD/USB volumes exist)
        if (state.roots.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.roots.forEachIndexed { idx, rootPath ->
                    val active = state.currentPath == rootPath || state.currentPath.startsWith("$rootPath/")
                    FilterChip(
                        selected = active,
                        onClick = { onNavigateTo(rootPath) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (idx == 0) Icons.Filled.Storage else Icons.Filled.SdStorage,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(if (idx == 0) "Internal storage" else File(rootPath).name) }
                    )
                }
            }
        }

        // Breadcrumbs row
        if (state.breadcrumbs.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.breadcrumbs.forEachIndexed { idx, path ->
                    if (idx > 0) {
                        Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    val label = if (idx == 0) "Shared Storage" else File(path).name
                    val isLast = idx == state.breadcrumbs.lastIndex
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                            textDecoration = if (!isLast) TextDecoration.Underline else TextDecoration.None
                        ),
                        color = if (isLast) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !isLast) {
                                selectedIds = emptySet()
                                onNavigateTo(path)
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        }

        // Body
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            if (state.isProtectedBlocked) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .padding(28.dp)
                        .testTag("protected_directory_banner"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "Protected system location",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = state.protectedReason
                            ?: "Android restricts direct third-party access to this location.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = { if (!onNavigateUp()) onClose() }) {
                        Text("Go back")
                    }
                }
            } else if (!state.isLoading && filteredDirs.isEmpty() && filteredFiles.isEmpty()) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "Folder is empty",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (searchQuery.isNotBlank()) "No files or folders match \"$searchQuery\"." else "Create a folder or text file using the toolbar above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (layoutMode == ViewLayoutMode.GRID) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    modifier = Modifier.widthIn(max = 960.dp).fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    gridItems(filteredDirs, key = { "dir_${it.path}" }, span = { GridItemSpan(maxLineSpan) }) { dir ->
                        DeviceFolderRow(
                            dir = dir,
                            onOpen = {
                                selectedIds = emptySet()
                                onNavigateTo(dir.path)
                            },
                            onRename = { dialog = BrowserDialog.RenameDir(dir) },
                            onDelete = { dialog = BrowserDialog.DeleteDir(dir) }
                        )
                    }
                    gridItems(filteredFiles, key = { "file_${it.id}" }) { entry ->
                        FileEntryGridTile(
                            entry = entry,
                            loadThumbnail = loadThumbnail,
                            selected = entry.id in selectedIds,
                            selectionMode = inSelection,
                            onLongPress = { selectedIds = selectedIds + entry.id },
                            onTap = {
                                if (inSelection) {
                                    selectedIds = if (entry.id in selectedIds) selectedIds - entry.id else selectedIds + entry.id
                                } else {
                                    onOpenFile(entry)
                                }
                            },
                            onMenuAction = { action ->
                                handleDeviceFileAction(
                                    entry = entry,
                                    action = action,
                                    onDetails = { detailsEntry = it },
                                    onShare = { onShareFiles(listOf(it)) },
                                    onRename = { dialog = BrowserDialog.RenameFile(it) },
                                    onCopy = { dialog = BrowserDialog.PickTargetFolder(listOf(it), copyMode = true) },
                                    onMove = { dialog = BrowserDialog.PickTargetFolder(listOf(it), copyMode = false) },
                                    onDelete = { dialog = BrowserDialog.DeleteFiles(listOf(it)) }
                                )
                            }
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredDirs, key = { "dir_${it.path}" }) { dir ->
                        DeviceFolderRow(
                            dir = dir,
                            onOpen = {
                                selectedIds = emptySet()
                                onNavigateTo(dir.path)
                            },
                            onRename = { dialog = BrowserDialog.RenameDir(dir) },
                            onDelete = { dialog = BrowserDialog.DeleteDir(dir) }
                        )
                    }
                    items(filteredFiles, key = { "file_${it.id}" }) { entry ->
                        FileEntryListTile(
                            entry = entry,
                            loadThumbnail = loadThumbnail,
                            selected = entry.id in selectedIds,
                            selectionMode = inSelection,
                            onLongPress = { selectedIds = selectedIds + entry.id },
                            onTap = {
                                if (inSelection) {
                                    selectedIds = if (entry.id in selectedIds) selectedIds - entry.id else selectedIds + entry.id
                                } else {
                                    onOpenFile(entry)
                                }
                            },
                            onFavorite = { onToggleFavorite(entry.id) },
                            onMenuAction = { action ->
                                handleDeviceFileAction(
                                    entry = entry,
                                    action = action,
                                    onDetails = { detailsEntry = it },
                                    onShare = { onShareFiles(listOf(it)) },
                                    onRename = { dialog = BrowserDialog.RenameFile(it) },
                                    onCopy = { dialog = BrowserDialog.PickTargetFolder(listOf(it), copyMode = true) },
                                    onMove = { dialog = BrowserDialog.PickTargetFolder(listOf(it), copyMode = false) },
                                    onDelete = { dialog = BrowserDialog.DeleteFiles(listOf(it)) }
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    when (val dlg = dialog) {
        is BrowserDialog.NewFolder -> TextPromptDialog(
            title = "New folder",
            label = "Folder name",
            onCancel = { dialog = null },
            onSave = { name ->
                dialog = null
                onCreateFolder(name)
            }
        )
        is BrowserDialog.NewTextFile -> CreateTextFileDialog(
            onCancel = { dialog = null },
            onCreate = { name, content ->
                dialog = null
                onCreateTextFile(name, content)
            }
        )
        is BrowserDialog.RenameDir -> TextPromptDialog(
            title = "Rename folder",
            label = "Folder name",
            initialValue = dlg.dir.name,
            onCancel = { dialog = null },
            onSave = { name ->
                dialog = null
                onRenameDirectory(dlg.dir, name)
            }
        )
        is BrowserDialog.RenameFile -> TextPromptDialog(
            title = "Rename file",
            label = "File name",
            initialValue = dlg.entry.name.substringBeforeLast('.', dlg.entry.name),
            onCancel = { dialog = null },
            onSave = { name ->
                dialog = null
                onRenameFile(dlg.entry, name)
            }
        )
        is BrowserDialog.DeleteDir -> ConfirmDialog(
            title = "Delete folder “${dlg.dir.name}”?",
            message = "This permanently deletes the folder and its contents from device storage.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { dialog = null },
            onConfirm = {
                dialog = null
                onDeleteDirectory(dlg.dir)
            }
        )
        is BrowserDialog.DeleteFiles -> ConfirmDialog(
            title = "Delete ${dlg.entries.size} file(s)?",
            message = "Selected device files will be permanently deleted from shared storage. This cannot be undone.",
            confirmLabel = "Delete permanently",
            isDestructive = true,
            onCancel = { dialog = null },
            onConfirm = {
                dialog = null
                selectedIds = emptySet()
                onDeleteFiles(dlg.entries)
            }
        )
        is BrowserDialog.PickTargetFolder -> DeviceDestinationPickerDialog(
            title = if (dlg.copyMode) "Copy ${dlg.entries.size} file(s) to" else "Move ${dlg.entries.size} file(s) to",
            initialPath = state.currentPath.ifBlank { state.roots.firstOrNull() ?: "" },
            roots = state.roots,
            listSubdirectories = listPickerSubdirectories,
            onCancel = { dialog = null },
            onSelect = { destPath ->
                dialog = null
                selectedIds = emptySet()
                if (dlg.copyMode) onCopyFiles(dlg.entries, destPath) else onMoveFiles(dlg.entries, destPath)
            }
        )
        null -> {}
    }

    detailsEntry?.let { entry ->
        FileEntryDetailsSheet(
            entry = entry,
            folderPathLabel = entry.externalPath?.let { File(it).parent ?: "Device storage" } ?: "Device storage",
            onComputeSha256 = { onComputeSha256(entry) },
            onDismiss = { detailsEntry = null }
        )
    }
}

private fun handleDeviceFileAction(
    entry: FileEntry,
    action: FileTileAction,
    onDetails: (FileEntry) -> Unit,
    onShare: (FileEntry) -> Unit,
    onRename: (FileEntry) -> Unit,
    onCopy: (FileEntry) -> Unit,
    onMove: (FileEntry) -> Unit,
    onDelete: (FileEntry) -> Unit
) {
    when (action) {
        FileTileAction.DETAILS -> onDetails(entry)
        FileTileAction.SHARE -> onShare(entry)
        FileTileAction.RENAME -> onRename(entry)
        FileTileAction.COPY -> onCopy(entry)
        FileTileAction.MOVE -> onMove(entry)
        FileTileAction.DELETE -> onDelete(entry)
        else -> {}
    }
}

@Composable
private fun DeviceFolderRow(
    dir: DeviceDirectoryNode,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (dir.isProtected) MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                    else MaterialTheme.colorScheme.primaryContainer
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (dir.isProtected) Icons.Filled.Lock else Icons.Filled.Folder,
                contentDescription = null,
                tint = if (dir.isProtected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = dir.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (dir.isProtected) {
                    "Restricted by Android Scoped Storage"
                } else {
                    "${dir.childDirCount} folders · ${dir.childFileCount} files · ${formatDateShort(dir.modifiedAt)}"
                },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!dir.isProtected) {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Folder actions")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceDestinationPickerDialog(
    title: String,
    initialPath: String,
    roots: List<String>,
    listSubdirectories: suspend (String) -> List<DeviceDirectoryNode>,
    onCancel: () -> Unit,
    onSelect: (String) -> Unit
) {
    var currentPath by remember(initialPath) { mutableStateOf(initialPath) }
    var subdirs by remember { mutableStateOf<List<DeviceDirectoryNode>>(emptyList()) }

    LaunchedEffect(currentPath) {
        if (currentPath.isNotBlank()) {
            subdirs = listSubdirectories(currentPath)
        }
    }

    val isAtRoot = roots.any { it == currentPath }
    val parentPath = if (!isAtRoot) File(currentPath).parentFile?.absolutePath else null

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = currentPath,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.primary
                )
                if (parentPath != null) {
                    TextButton(onClick = { currentPath = parentPath }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Up to ${File(parentPath).name}")
                    }
                }
                LazyColumn(modifier = Modifier.height(240.dp)) {
                    items(subdirs, key = { it.path }) { dir ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { currentPath = dir.path }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(dir.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSelect(currentPath) },
                enabled = currentPath.isNotBlank()
            ) {
                Text("Select this folder")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    )
}
