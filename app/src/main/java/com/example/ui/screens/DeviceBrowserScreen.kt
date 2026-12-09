package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.data.StoragePermissionStatus
import com.example.model.DeviceDirectoryNode
import com.example.model.FileEntry
import com.example.model.FileLayoutMode
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.model.formatBytes
import com.example.model.formatDateShort
import com.example.ui.DeviceBrowserUiState
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.FileEntryDetailsSheet
import com.example.ui.components.FileEntryGridTile
import com.example.ui.components.FileEntryListTile
import com.example.ui.components.FileTileAction
import com.example.ui.components.StoragePermissionCard
import com.example.ui.components.TextPromptDialog
import com.example.ui.theme.JetBrainsMonoFamily
import java.io.File

private data class DeviceTransferDialogState(
    val sourcePaths: List<String>,
    val copyMode: Boolean
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceBrowserScreen(
    state: DeviceBrowserUiState,
    permissionStatus: StoragePermissionStatus,
    onRequestStoragePermission: () -> Unit,
    onNavigateInto: (String) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onNavigateUp: () -> Unit,
    onSwitchRoot: (File) -> Unit,
    onRefresh: () -> Unit,
    onSetSort: (SortField, SortDirection) -> Unit,
    onLoadMore: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameNode: (String, String) -> Unit,
    onCopyPaths: (List<String>, String) -> Unit,
    onMovePaths: (List<String>, String) -> Unit,
    onDeletePaths: (List<String>) -> Unit,
    onCopyToAppLibrary: (FileEntry) -> Unit,
    onOpenFile: (FileEntry) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onShareFiles: (List<FileEntry>) -> Unit,
    onComputeSha256: suspend (FileEntry) -> String?,
    loadThumbnail: suspend (FileEntry) -> Bitmap?,
    listSubdirectories: suspend (File) -> List<File>,
    onClose: () -> Unit,
    onCompressZip: (FileEntry, String) -> Unit = { _, _ -> },
    onAddToPlaylist: (FileEntry) -> Unit = {}
) {
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var layoutMode by remember { mutableStateOf(FileLayoutMode.LIST) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionActive by remember { mutableStateOf(false) }

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DeviceDirectoryNode?>(null) }
    var deleteConfirmPaths by remember { mutableStateOf<List<String>?>(null) }
    var transferDialog by remember { mutableStateOf<DeviceTransferDialogState?>(null) }
    var detailsEntry by remember { mutableStateOf<FileEntry?>(null) }
    var compressTarget by remember { mutableStateOf<FileEntry?>(null) }

    val inSelectionMode = selectionActive || selectedPaths.isNotEmpty()

    LaunchedEffect(state.currentDir?.path) {
        selectedPaths = emptySet()
        selectionActive = false
    }

    BackHandler {
        when {
            inSelectionMode -> {
                selectedPaths = emptySet()
                selectionActive = false
            }
            searching -> {
                searching = false
                query = ""
            }
            state.breadcrumbs.size > 1 -> onNavigateUp()
            else -> onClose()
        }
    }

    val filteredNodes = remember(state.nodes, query) {
        if (query.isBlank()) {
            state.nodes
        } else {
            state.nodes.filter { it.name.contains(query, ignoreCase = true) }
        }
    }
    val visibleNodes = remember(filteredNodes, state.visibleLimit) {
        filteredNodes.take(state.visibleLimit)
    }

    fun toggleSelect(path: String) {
        val next = selectedPaths.toMutableSet()
        if (!next.add(path)) next.remove(path)
        selectedPaths = next
        if (next.isEmpty()) selectionActive = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (inSelectionMode) {
                        selectedPaths = emptySet()
                        selectionActive = false
                    } else if (state.breadcrumbs.size > 1) {
                        onNavigateUp()
                    } else {
                        onClose()
                    }
                },
                modifier = Modifier.testTag("device_browser_back_button")
            ) {
                Icon(
                    imageVector = if (inSelectionMode) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = if (inSelectionMode) "Cancel selection" else "Back"
                )
            }

            AnimatedContent(
                targetState = searching && !inSelectionMode,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "device_browser_search_header",
                modifier = Modifier.weight(1f)
            ) { isSearching ->
                if (isSearching) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { inner ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (query.isEmpty()) {
                                    Text(
                                        text = "Filter this folder",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                inner()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("device_browser_search_input")
                    )
                } else {
                    Column {
                        Text(
                            text = if (inSelectionMode) {
                                "${selectedPaths.size} selected"
                            } else {
                                state.currentDir?.name?.takeIf { it.isNotBlank() } ?: "Device storage"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!inSelectionMode && state.currentDir != null) {
                            Text(
                                text = state.currentDir.path,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (inSelectionMode) {
                val chosenFileEntries = state.nodes
                    .filter { it.path in selectedPaths && !it.isDirectory }
                    .mapNotNull { it.entry }
                if (chosenFileEntries.isNotEmpty()) {
                    IconButton(onClick = { onShareFiles(chosenFileEntries) }) {
                        Icon(Icons.Filled.Share, contentDescription = "Share selected")
                    }
                }
                if (selectedPaths.size == 1) {
                    val singleNode = state.nodes.find { it.path == selectedPaths.first() }
                    if (singleNode != null && !singleNode.isRestricted) {
                        IconButton(onClick = { renameTarget = singleNode }) {
                            Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = "Rename selected")
                        }
                    }
                }
                IconButton(
                    onClick = {
                        if (selectedPaths.isNotEmpty()) {
                            transferDialog = DeviceTransferDialogState(selectedPaths.toList(), copyMode = true)
                        }
                    },
                    enabled = selectedPaths.isNotEmpty(),
                    modifier = Modifier.testTag("device_browser_copy_selected")
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy selected")
                }
                IconButton(
                    onClick = {
                        if (selectedPaths.isNotEmpty()) {
                            transferDialog = DeviceTransferDialogState(selectedPaths.toList(), copyMode = false)
                        }
                    },
                    enabled = selectedPaths.isNotEmpty(),
                    modifier = Modifier.testTag("device_browser_move_selected")
                ) {
                    Icon(Icons.Filled.DriveFileMove, contentDescription = "Move selected")
                }
                IconButton(
                    onClick = {
                        if (selectedPaths.isNotEmpty()) {
                            deleteConfirmPaths = selectedPaths.toList()
                        }
                    },
                    enabled = selectedPaths.isNotEmpty(),
                    modifier = Modifier.testTag("device_browser_delete_selected")
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete selected", tint = MaterialTheme.colorScheme.error)
                }
            } else {
                IconButton(
                    onClick = {
                        searching = !searching
                        if (!searching) query = ""
                    }
                ) {
                    Icon(
                        imageVector = if (searching) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (searching) "Close search" else "Search folder"
                    )
                }
                if (state.nodes.isNotEmpty()) {
                    IconButton(onClick = { selectionActive = true }) {
                        Icon(Icons.Filled.CheckBox, contentDescription = "Multi-select")
                    }
                }
                if (state.currentDir != null && !state.isRestricted) {
                    IconButton(
                        onClick = { showCreateFolderDialog = true },
                        modifier = Modifier.testTag("device_browser_new_folder_button")
                    ) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = "New folder")
                    }
                }
                IconButton(
                    onClick = {
                        layoutMode = if (layoutMode == FileLayoutMode.LIST) FileLayoutMode.GRID else FileLayoutMode.LIST
                    }
                ) {
                    Icon(
                        imageVector = if (layoutMode == FileLayoutMode.LIST) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList,
                        contentDescription = "Toggle grid/list"
                    )
                }
                Box {
                    IconButton(
                        onClick = { sortMenuExpanded = true },
                        modifier = Modifier.testTag("device_browser_sort_button")
                    ) {
                        Icon(Icons.Filled.SwapVert, contentDescription = "Sort options")
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        SortField.entries.forEach { field ->
                            val active = state.sortField == field
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = field.label,
                                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (active) {
                                            Icon(
                                                imageVector = if (state.sortDirection == SortDirection.ASC) {
                                                    Icons.Filled.ArrowUpward
                                                } else {
                                                    Icons.Filled.ArrowDownward
                                                },
                                                contentDescription = state.sortDirection.label,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    sortMenuExpanded = false
                                    val nextDir = if (state.sortField == field) {
                                        if (state.sortDirection == SortDirection.ASC) SortDirection.DESC else SortDirection.ASC
                                    } else {
                                        SortDirection.ASC
                                    }
                                    onSetSort(field, nextDir)
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh folder")
                }
            }
        }

        // Storage Volume Switcher + Breadcrumbs
        if (state.availableRoots.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.availableRoots.forEachIndexed { idx, root ->
                    val selected = state.rootDir?.path == root.path
                    FilterChip(
                        selected = selected,
                        onClick = { onSwitchRoot(root) },
                        label = { Text(if (idx == 0) "Internal storage" else root.name.ifBlank { "Volume ${idx + 1}" }) }
                    )
                }
            }
        }

        if (state.breadcrumbs.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.breadcrumbs.forEachIndexed { idx, dir ->
                    if (idx > 0) {
                        Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    val isLast = idx == state.breadcrumbs.lastIndex
                    val label = if (idx == 0) "Internal Storage" else dir.name
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                            textDecoration = if (!isLast) TextDecoration.Underline else TextDecoration.None
                        ),
                        color = if (isLast) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable { onNavigateBreadcrumb(idx) }
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            when {
                permissionStatus != StoragePermissionStatus.GRANTED -> {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StoragePermissionCard(
                            status = permissionStatus,
                            onRequestPermission = onRequestStoragePermission
                        )
                    }
                }
                state.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                state.error != null || state.isRestricted -> {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (state.isRestricted) Icons.Filled.Lock else Icons.Filled.FolderOpen,
                            contentDescription = null,
                            tint = if (state.isRestricted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = if (state.isRestricted) "Restricted Android directory" else "Cannot open directory",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = state.error ?: "This folder cannot be read due to Android storage permissions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (state.breadcrumbs.size > 1) {
                                OutlinedButton(onClick = onNavigateUp) { Text("Go back") }
                            }
                            Button(onClick = onRefresh) { Text("Retry") }
                        }
                    }
                }
                visibleNodes.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(52.dp)
                        )
                        Text(
                            text = if (query.isNotBlank()) "No matches in this folder" else "This folder is empty",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (query.isNotBlank()) {
                                "Try a different filter or search across all discovered files."
                            } else {
                                "No files or subfolders were found inside ${state.currentDir?.name ?: "this directory"}."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                layoutMode == FileLayoutMode.GRID -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 168.dp),
                        modifier = Modifier
                            .widthIn(max = 960.dp)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        gridItems(visibleNodes, key = { it.path }) { node ->
                            val entry = node.entry
                            if (node.isDirectory || entry == null) {
                                DeviceFolderRowCard(
                                    node = node,
                                    selected = node.path in selectedPaths,
                                    selectionMode = inSelectionMode,
                                    onTap = {
                                        if (inSelectionMode) {
                                            toggleSelect(node.path)
                                        } else if (node.isRestricted) {
                                            onNavigateInto(node.path)
                                        } else {
                                            onNavigateInto(node.path)
                                        }
                                    },
                                    onLongPress = {
                                        selectionActive = true
                                        selectedPaths = selectedPaths + node.path
                                    },
                                    onRename = { renameTarget = node },
                                    onCopy = { transferDialog = DeviceTransferDialogState(listOf(node.path), copyMode = true) },
                                    onMove = { transferDialog = DeviceTransferDialogState(listOf(node.path), copyMode = false) },
                                    onDelete = { deleteConfirmPaths = listOf(node.path) }
                                )
                            } else {
                                FileEntryGridTile(
                                    entry = entry,
                                    loadThumbnail = loadThumbnail,
                                    selected = node.path in selectedPaths,
                                    selectionMode = inSelectionMode,
                                    onLongPress = {
                                        selectionActive = true
                                        selectedPaths = selectedPaths + node.path
                                    },
                                    onTap = {
                                        if (inSelectionMode) toggleSelect(node.path) else onOpenFile(entry)
                                    },
                                    onMenuAction = { action ->
                                        when (action) {
                                            FileTileAction.DETAILS -> detailsEntry = entry
                                            FileTileAction.SHARE -> onShareFiles(listOf(entry))
                                            FileTileAction.RENAME -> renameTarget = node
                                            FileTileAction.COPY -> transferDialog = DeviceTransferDialogState(listOf(node.path), copyMode = true)
                                            FileTileAction.MOVE -> transferDialog = DeviceTransferDialogState(listOf(node.path), copyMode = false)
                                            FileTileAction.DUPLICATE -> onCopyToAppLibrary(entry)
                                            FileTileAction.COMPRESS_ZIP -> compressTarget = entry
                                            FileTileAction.ADD_TO_PLAYLIST -> onAddToPlaylist(entry)
                                            FileTileAction.DELETE -> deleteConfirmPaths = listOf(node.path)
                                        }
                                    }
                                )
                            }
                        }

                        if (filteredNodes.size > visibleNodes.size) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                LoadMoreRow(
                                    shown = visibleNodes.size,
                                    total = filteredNodes.size,
                                    onLoadMore = onLoadMore
                                )
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .widthIn(max = 840.dp)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(visibleNodes, key = { it.path }) { node ->
                            val entry = node.entry
                            if (node.isDirectory || entry == null) {
                                DeviceFolderRowCard(
                                    node = node,
                                    selected = node.path in selectedPaths,
                                    selectionMode = inSelectionMode,
                                    onTap = {
                                        if (inSelectionMode) toggleSelect(node.path) else onNavigateInto(node.path)
                                    },
                                    onLongPress = {
                                        selectionActive = true
                                        selectedPaths = selectedPaths + node.path
                                    },
                                    onRename = { renameTarget = node },
                                    onCopy = { transferDialog = DeviceTransferDialogState(listOf(node.path), copyMode = true) },
                                    onMove = { transferDialog = DeviceTransferDialogState(listOf(node.path), copyMode = false) },
                                    onDelete = { deleteConfirmPaths = listOf(node.path) }
                                )
                            } else {
                                FileEntryListTile(
                                    entry = entry,
                                    loadThumbnail = loadThumbnail,
                                    selected = node.path in selectedPaths,
                                    selectionMode = inSelectionMode,
                                    onLongPress = {
                                        selectionActive = true
                                        selectedPaths = selectedPaths + node.path
                                    },
                                    onTap = {
                                        if (inSelectionMode) toggleSelect(node.path) else onOpenFile(entry)
                                    },
                                    onFavorite = { onToggleFavorite(entry.id) },
                                    onMenuAction = { action ->
                                        when (action) {
                                            FileTileAction.DETAILS -> detailsEntry = entry
                                            FileTileAction.SHARE -> onShareFiles(listOf(entry))
                                            FileTileAction.RENAME -> renameTarget = node
                                            FileTileAction.COPY -> transferDialog = DeviceTransferDialogState(listOf(node.path), copyMode = true)
                                            FileTileAction.MOVE -> transferDialog = DeviceTransferDialogState(listOf(node.path), copyMode = false)
                                            FileTileAction.DUPLICATE -> onCopyToAppLibrary(entry)
                                            FileTileAction.COMPRESS_ZIP -> compressTarget = entry
                                            FileTileAction.ADD_TO_PLAYLIST -> onAddToPlaylist(entry)
                                            FileTileAction.DELETE -> deleteConfirmPaths = listOf(node.path)
                                        }
                                    }
                                )
                            }
                        }

                        if (filteredNodes.size > visibleNodes.size) {
                            item {
                                LoadMoreRow(
                                    shown = visibleNodes.size,
                                    total = filteredNodes.size,
                                    onLoadMore = onLoadMore
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        TextPromptDialog(
            title = "New folder",
            label = "Folder name",
            onCancel = { showCreateFolderDialog = false },
            onSave = { name ->
                showCreateFolderDialog = false
                onCreateFolder(name)
            }
        )
    }

    renameTarget?.let { target ->
        val initialBase = if (target.isDirectory) target.name else target.name.substringBeforeLast('.', target.name)
        TextPromptDialog(
            title = if (target.isDirectory) "Rename folder" else "Rename file",
            label = "New name",
            initialValue = initialBase,
            onCancel = { renameTarget = null },
            onSave = { newName ->
                val path = target.path
                renameTarget = null
                onRenameNode(path, newName)
            }
        )
    }

    deleteConfirmPaths?.let { paths ->
        val singleName = if (paths.size == 1) File(paths.first()).name else "${paths.size} items"
        ConfirmDialog(
            title = "Permanently delete $singleName?",
            message = "This permanently removes the selected item(s) from shared device storage. This cannot be undone from PD PLAYER.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { deleteConfirmPaths = null },
            onConfirm = {
                deleteConfirmPaths = null
                selectedPaths = emptySet()
                selectionActive = false
                onDeletePaths(paths)
            }
        )
    }

    transferDialog?.let { req ->
        val startDir = state.currentDir ?: state.rootDir
        if (startDir != null) {
            DeviceFolderPickerDialog(
                title = if (req.copyMode) "Copy ${req.sourcePaths.size} item(s) to" else "Move ${req.sourcePaths.size} item(s) to",
                confirmLabel = if (req.copyMode) "Copy here" else "Move here",
                rootDir = state.rootDir ?: startDir,
                initialDir = startDir,
                listSubdirectories = listSubdirectories,
                onDismiss = { transferDialog = null },
                onConfirm = { destDir ->
                    transferDialog = null
                    selectedPaths = emptySet()
                    selectionActive = false
                    if (req.copyMode) {
                        onCopyPaths(req.sourcePaths, destDir.path)
                    } else {
                        onMovePaths(req.sourcePaths, destDir.path)
                    }
                }
            )
        }
    }

    detailsEntry?.let { entry ->
        FileEntryDetailsSheet(
            entry = entry,
            folderPathLabel = entry.deviceFilePath ?: "Shared storage",
            onComputeSha256 = { onComputeSha256(entry) },
            onDismiss = { detailsEntry = null }
        )
    }

    compressTarget?.let { target ->
        val defaultZip = "${target.name.substringBeforeLast('.', target.name)}.zip"
        TextPromptDialog(
            title = "Compress to ZIP archive",
            label = "Archive filename",
            initialValue = defaultZip,
            onCancel = { compressTarget = null },
            onSave = { archiveName ->
                compressTarget = null
                onCompressZip(target, archiveName)
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceFolderRowCard(
    node: DeviceDirectoryNode,
    selected: Boolean,
    selectionMode: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onRename: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surface
            )
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                RoundedCornerShape(16.dp)
            )
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag("device_folder_row_${node.name}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (node.isRestricted) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                    else MaterialTheme.colorScheme.primaryContainer
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when {
                    selectionMode && selected -> Icons.Filled.Check
                    node.isRestricted -> Icons.Filled.Lock
                    else -> Icons.Filled.Folder
                },
                contentDescription = if (node.isRestricted) "Restricted folder" else "Folder",
                tint = if (node.isRestricted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = node.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = when {
                node.isRestricted -> "Restricted by Android"
                node.childCount != null -> "${node.childCount} items · ${formatDateShort(node.modifiedAt)}"
                else -> formatDateShort(node.modifiedAt)
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                color = if (node.isRestricted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!selectionMode && !node.isRestricted) {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Folder actions")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menuExpanded = false; onRename() })
                    DropdownMenuItem(text = { Text("Copy to…") }, onClick = { menuExpanded = false; onCopy() })
                    DropdownMenuItem(text = { Text("Move to…") }, onClick = { menuExpanded = false; onMove() })
                    DropdownMenuItem(
                        text = { Text("Delete permanently", color = MaterialTheme.colorScheme.error) },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadMoreRow(
    shown: Int,
    total: Int,
    onLoadMore: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(onClick = onLoadMore, shape = RoundedCornerShape(999.dp)) {
            Text("Showing $shown of $total · Load more")
        }
    }
}

@Composable
private fun DeviceFolderPickerDialog(
    title: String,
    confirmLabel: String,
    rootDir: File,
    initialDir: File,
    listSubdirectories: suspend (File) -> List<File>,
    onDismiss: () -> Unit,
    onConfirm: (File) -> Unit
) {
    var currentDir by remember(initialDir.path) { mutableStateOf(initialDir) }
    var subdirs by remember { mutableStateOf<List<File>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(currentDir.path) {
        loading = true
        subdirs = listSubdirectories(currentDir)
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = currentDir.path,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (currentDir.canonicalPath != rootDir.canonicalPath && currentDir.parentFile != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                currentDir.parentFile?.let { currentDir = it }
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Up one folder", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                if (loading) {
                    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (subdirs.isEmpty()) {
                    Text(
                        text = "No writable subfolders here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(subdirs, key = { it.path }) { dir ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { currentDir = dir }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = dir.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(currentDir) }, shape = RoundedCornerShape(12.dp)) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
