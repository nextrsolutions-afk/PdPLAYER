package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LibraryState
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileSectionMode
import com.example.model.LibraryFolder
import com.example.model.MediaItem
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SavedPlaylist
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.model.ViewLayoutMode
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.CreateTextFileDialog
import com.example.ui.components.FileEntryDetailsSheet
import com.example.ui.components.FileEntryGridTile
import com.example.ui.components.FileEntryListTile
import com.example.ui.components.FileTileAction
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.components.TextPromptDialog
import com.example.ui.theme.JetBrainsMonoFamily

private sealed class FileTextDialog {
    data object NewFolder : FileTextDialog()
    data class RenameFolder(val folder: LibraryFolder) : FileTextDialog()
    data class RenameItem(val entry: FileEntry, val initialBase: String) : FileTextDialog()
    data class NewPlaylist(val seedItemId: String?) : FileTextDialog()
    data class CompressZip(val entryIds: Set<String>) : FileTextDialog()
}

private sealed class FileConfirmDialog {
    data class DeleteFolder(val folder: LibraryFolder) : FileConfirmDialog()
    data class DeleteEntry(val entry: FileEntry) : FileConfirmDialog()
    data class DeleteSelected(val ids: Set<String>) : FileConfirmDialog()
    data class DeletePlaylist(val playlist: SavedPlaylist) : FileConfirmDialog()
}

enum class FileSubScreen {
    MAIN,
    STORAGE_DASHBOARD,
    LARGE_FILES,
    DUPLICATES,
    OLD_MEDIA,
    RECYCLE_BIN,
    INSTALLED_APPS,
    SAF_BROWSER
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FileManagerScreen(
    state: LibraryState,
    subScreen: FileSubScreen,
    onChangeSubScreen: (FileSubScreen) -> Unit,
    requestedCategoryFilter: FileCategory? = null,
    onClearRequestedCategory: () -> Unit = {},
    storageOverview: com.example.model.StorageOverview?,
    loadThumbnail: suspend (FileEntry) -> Bitmap?,
    onRefreshStorage: () -> Unit,
    onImportClick: (String) -> Unit,
    onLinkExternalFolder: () -> Unit,
    onOpenSafFolder: (Uri, String) -> Unit,
    onOpenFile: (FileEntry, List<FileEntry>) -> Unit,
    onOpenMediaQueue: (List<MediaItem>, Int) -> Unit,
    onShareFiles: (List<FileEntry>) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onCreateFolder: (String, String) -> Unit,
    onCreateTextFile: (String, String, String) -> Unit,
    onRenameFolder: (String, String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onRenameItem: (String, String) -> Unit,
    onDuplicateItem: (String) -> Unit,
    onCopyItems: (Set<String>, String) -> Unit,
    onMoveItems: (Set<String>, String) -> Unit,
    onDeleteItems: (Set<String>) -> Unit,
    onCompressToZip: (Set<String>, String, String) -> Unit,
    onComputeSha256: suspend (String) -> String?,
    onCreatePlaylist: (String, List<String>) -> Unit,
    onAddToPlaylist: (String, String) -> Unit,
    onRemoveFromPlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    subScreenContent: @Composable (FileSubScreen) -> Unit,
    modifier: Modifier = Modifier
) {
    if (subScreen != FileSubScreen.MAIN) {
        subScreenContent(subScreen)
        return
    }

    var section by remember { mutableStateOf(FileSectionMode.OVERVIEW) }
    var categoryFilter by remember { mutableStateOf<FileCategory?>(null) }
    var sortField by remember { mutableStateOf(SortField.NAME) }
    var sortDirection by remember { mutableStateOf(SortDirection.ASC) }
    var layoutMode by remember { mutableStateOf(ViewLayoutMode.LIST) }
    var folderId by remember { mutableStateOf<String?>(null) }
    var activePlaylistId by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionActive by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    var textDialog by remember { mutableStateOf<FileTextDialog?>(null) }
    var showCreateTextDialog by remember { mutableStateOf(false) }
    var confirmDialog by remember { mutableStateOf<FileConfirmDialog?>(null) }
    var moveIds by remember { mutableStateOf<Set<String>?>(null) }
    var copyIds by remember { mutableStateOf<Set<String>?>(null) }
    var playlistTargetItemId by remember { mutableStateOf<String?>(null) }
    var detailsEntry by remember { mutableStateOf<FileEntry?>(null) }

    LaunchedEffect(Unit) {
        onRefreshStorage()
    }

    LaunchedEffect(requestedCategoryFilter) {
        if (requestedCategoryFilter != null) {
            section = FileSectionMode.ALL_FILES
            categoryFilter = requestedCategoryFilter
            folderId = null
            activePlaylistId = null
            searching = false
            query = ""
            onClearRequestedCategory()
        }
    }

    val foldersMode = section == FileSectionMode.FOLDERS
    val playlistsMode = section == FileSectionMode.PLAYLISTS
    val overviewMode = section == FileSectionMode.OVERVIEW && !searching && folderId == null && categoryFilter == null
    val activeFolderId = if (foldersMode) (folderId ?: ROOT_FOLDER_ID) else folderId
    val activeFolder = activeFolderId?.let { id -> state.folders.find { it.id == id } }
    val activePlaylist = activePlaylistId?.let { pid -> state.playlists.find { it.id == pid } }
    val inSelectionMode = selectionActive || selected.isNotEmpty()

    BackHandler(enabled = !overviewMode || inSelectionMode || searching) {
        when {
            inSelectionMode -> {
                selected = emptySet()
                selectionActive = false
            }
            searching -> {
                searching = false
                query = ""
            }
            playlistsMode && activePlaylistId != null -> activePlaylistId = null
            foldersMode && (folderId ?: ROOT_FOLDER_ID) != ROOT_FOLDER_ID -> {
                val cur = state.folders.find { it.id == folderId }
                folderId = cur?.parentId ?: ROOT_FOLDER_ID
            }
            else -> {
                section = FileSectionMode.OVERVIEW
                folderId = null
                categoryFilter = null
            }
        }
    }

    val visibleEntries = remember(
        state.files,
        state.playlists,
        section,
        categoryFilter,
        foldersMode,
        playlistsMode,
        folderId,
        activePlaylistId,
        query,
        sortField,
        sortDirection
    ) {
        val base: List<FileEntry> = when {
            playlistsMode && activePlaylist != null -> {
                val byId = state.files.associateBy { it.id }
                activePlaylist.itemIds.mapNotNull { byId[it] }
            }
            playlistsMode -> emptyList()
            foldersMode -> state.filesFor(folderId = folderId ?: ROOT_FOLDER_ID)
            folderId != null -> state.filesFor(folderId = folderId)
            section == FileSectionMode.RECENT -> state.recentlyOpenedFiles
            section == FileSectionMode.FAVORITES -> state.filesFor(favoritesOnly = true)
            else -> state.filesFor()
        }
        val filtered = base.filter { entry ->
            val matchesCat = categoryFilter == null || entry.category == categoryFilter
            val matchesQuery = query.isBlank() || entry.name.contains(query, ignoreCase = true)
            matchesCat && matchesQuery
        }
        val sorted = when (sortField) {
            SortField.NAME -> filtered.sortedBy { it.name.lowercase() }
            SortField.DATE_MODIFIED -> filtered.sortedBy { it.modifiedAt.takeIf { m -> m > 0L } ?: it.addedAt }
            SortField.SIZE -> filtered.sortedBy { it.sizeBytes }
            SortField.TYPE -> filtered.sortedBy { it.category.label + "_" + it.name.lowercase() }
        }
        if (sortDirection == SortDirection.DESC) sorted.reversed() else sorted
    }

    val childFolders = if (foldersMode) {
        state.childFolders(activeFolderId ?: ROOT_FOLDER_ID)
            .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
    } else {
        emptyList()
    }

    val breadcrumbs = if (foldersMode && activeFolderId != null && activeFolderId != ROOT_FOLDER_ID) {
        state.folderPath(activeFolderId)
    } else {
        emptyList()
    }

    fun clearSelection() {
        selected = emptySet()
        selectionActive = false
    }

    fun toggleSelect(id: String) {
        val next = selected.toMutableSet()
        if (!next.add(id)) next.remove(id)
        selected = next
        if (next.isEmpty()) selectionActive = false
    }

    fun handleEntryAction(entry: FileEntry, action: FileTileAction) {
        when (action) {
            FileTileAction.DETAILS -> detailsEntry = entry
            FileTileAction.SHARE -> onShareFiles(listOf(entry))
            FileTileAction.RENAME -> {
                val base = entry.name.substringBeforeLast('.', entry.name)
                textDialog = FileTextDialog.RenameItem(entry, base)
            }
            FileTileAction.COPY -> copyIds = setOf(entry.id)
            FileTileAction.MOVE -> moveIds = setOf(entry.id)
            FileTileAction.DUPLICATE -> onDuplicateItem(entry.id)
            FileTileAction.COMPRESS_ZIP -> textDialog = FileTextDialog.CompressZip(setOf(entry.id))
            FileTileAction.ADD_TO_PLAYLIST -> playlistTargetItemId = entry.id
            FileTileAction.DELETE -> {
                if (playlistsMode && activePlaylist != null) {
                    onRemoveFromPlaylist(activePlaylist.id, entry.id)
                } else {
                    confirmDialog = FileConfirmDialog.DeleteEntry(entry)
                }
            }
        }
    }

    val heading = when {
        inSelectionMode -> "${selected.size} selected"
        playlistsMode && activePlaylist != null -> activePlaylist.name
        activeFolder != null -> activeFolder.name
        categoryFilter != null -> categoryFilter!!.label
        else -> "Files"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if ((folderId != null && folderId != ROOT_FOLDER_ID) || (playlistsMode && activePlaylistId != null)) {
                IconButton(
                    onClick = {
                        if (playlistsMode && activePlaylistId != null) activePlaylistId = null
                        else folderId = state.folders.find { it.id == folderId }?.parentId ?: ROOT_FOLDER_ID
                        clearSelection()
                    },
                    modifier = Modifier.testTag("files_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            } else if (inSelectionMode) {
                IconButton(
                    onClick = { clearSelection() },
                    modifier = Modifier.testTag("files_cancel_selection_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel selection")
                }
            }

            if (searching) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { inner ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (query.isEmpty()) {
                                Text("Search files & folders", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            inner()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                        .testTag("files_search_input")
                )
            } else {
                Text(
                    text = heading,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )
            }

            if (inSelectionMode) {
                IconButton(onClick = {
                    selected = if (selected.size == visibleEntries.size) emptySet()
                    else visibleEntries.map { it.id }.toSet()
                }) {
                    Icon(Icons.Filled.SelectAll, contentDescription = "Select all")
                }
                IconButton(
                    onClick = {
                        val chosen = state.files.filter { it.id in selected }
                        if (chosen.isNotEmpty()) onShareFiles(chosen)
                    },
                    enabled = selected.isNotEmpty()
                ) {
                    Icon(Icons.Filled.Share, contentDescription = "Share selected")
                }
                IconButton(
                    onClick = { if (selected.isNotEmpty()) copyIds = selected },
                    enabled = selected.isNotEmpty()
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy selected")
                }
                IconButton(
                    onClick = { if (selected.isNotEmpty()) moveIds = selected },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("files_move_selected_button")
                ) {
                    Icon(Icons.Filled.DriveFileMove, contentDescription = "Move selected")
                }
                IconButton(
                    onClick = { if (selected.isNotEmpty()) textDialog = FileTextDialog.CompressZip(selected) },
                    enabled = selected.isNotEmpty()
                ) {
                    Icon(Icons.Filled.FolderZip, contentDescription = "Compress to ZIP")
                }
                IconButton(
                    onClick = { if (selected.isNotEmpty()) confirmDialog = FileConfirmDialog.DeleteSelected(selected) },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("files_delete_selected_button")
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete selected", tint = MaterialTheme.colorScheme.error)
                }
            } else {
                IconButton(
                    onClick = {
                        searching = !searching
                        if (!searching) query = ""
                        if (searching && section == FileSectionMode.OVERVIEW) {
                            section = FileSectionMode.ALL_FILES
                        }
                    },
                    modifier = Modifier.testTag("files_search_button")
                ) {
                    Icon(
                        imageVector = if (searching) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (searching) "Close search" else "Search"
                    )
                }

                if (!overviewMode && visibleEntries.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            layoutMode = if (layoutMode == ViewLayoutMode.LIST) ViewLayoutMode.GRID else ViewLayoutMode.LIST
                        }
                    ) {
                        Icon(
                            imageVector = if (layoutMode == ViewLayoutMode.LIST) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList,
                            contentDescription = "Toggle grid/list"
                        )
                    }
                    IconButton(
                        onClick = { selectionActive = true },
                        modifier = Modifier.testTag("files_select_mode_button")
                    ) {
                        Icon(Icons.Filled.CheckBox, contentDescription = "Select files")
                    }
                }

                if (foldersMode) {
                    IconButton(
                        onClick = { textDialog = FileTextDialog.NewFolder },
                        modifier = Modifier.testTag("files_new_folder_button")
                    ) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = "New folder")
                    }
                    IconButton(onClick = { showCreateTextDialog = true }) {
                        Icon(Icons.Filled.NoteAdd, contentDescription = "New text file")
                    }
                } else if (playlistsMode && activePlaylist == null) {
                    IconButton(
                        onClick = { textDialog = FileTextDialog.NewPlaylist(null) },
                        modifier = Modifier.testTag("files_new_playlist_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "New playlist")
                    }
                }

                if (!overviewMode) {
                    Box {
                        IconButton(
                            onClick = { sortMenuExpanded = true },
                            modifier = Modifier.testTag("files_sort_button")
                        ) {
                            Icon(Icons.Filled.SwapVert, contentDescription = "Sort files")
                        }
                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            SortField.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.label,
                                            color = if (sortField == option) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = if (sortField == option) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        if (sortField == option) {
                                            sortDirection = if (sortDirection == SortDirection.ASC) SortDirection.DESC else SortDirection.ASC
                                        } else {
                                            sortField = option
                                            sortDirection = if (option == SortField.SIZE || option == SortField.DATE_MODIFIED) {
                                                SortDirection.DESC
                                            } else SortDirection.ASC
                                        }
                                        sortMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = { onImportClick(activeFolderId ?: ROOT_FOLDER_ID) },
                    modifier = Modifier.testTag("files_add_media_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add files")
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if ((folderId == null || folderId == ROOT_FOLDER_ID) && activePlaylistId == null && !searching) {
                    item {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FileSectionMode.entries.forEach { tabView ->
                                val active = section == tabView
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (active) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surface
                                        )
                                        .clickable {
                                            section = tabView
                                            folderId = if (tabView == FileSectionMode.FOLDERS) ROOT_FOLDER_ID else null
                                            activePlaylistId = null
                                            if (tabView != FileSectionMode.ALL_FILES) categoryFilter = null
                                            clearSelection()
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                        .testTag("file_view_tab_${tabView.name.lowercase()}")
                                ) {
                                    Text(
                                        text = tabView.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                if (overviewMode) {
                    item {
                        FileManagerOverviewContent(
                            state = state,
                            storageOverview = storageOverview,
                            loadThumbnail = loadThumbnail,
                            onSelectCategory = { cat ->
                                categoryFilter = cat
                                section = FileSectionMode.ALL_FILES
                            },
                            onOpenLibraryRoot = {
                                section = FileSectionMode.FOLDERS
                                folderId = ROOT_FOLDER_ID
                            },
                            onOpenStorageDashboard = { onChangeSubScreen(FileSubScreen.STORAGE_DASHBOARD) },
                            onOpenLargeFiles = { onChangeSubScreen(FileSubScreen.LARGE_FILES) },
                            onOpenDuplicates = { onChangeSubScreen(FileSubScreen.DUPLICATES) },
                            onOpenOldMedia = { onChangeSubScreen(FileSubScreen.OLD_MEDIA) },
                            onOpenRecycleBin = { onChangeSubScreen(FileSubScreen.RECYCLE_BIN) },
                            onOpenInstalledApps = { onChangeSubScreen(FileSubScreen.INSTALLED_APPS) },
                            onOpenSafFolder = { uri, label ->
                                onOpenSafFolder(uri, label)
                                onChangeSubScreen(FileSubScreen.SAF_BROWSER)
                            },
                            onLinkExternalFolder = onLinkExternalFolder,
                            onOpenFile = { entry -> onOpenFile(entry, state.files) },
                            onToggleFavorite = onToggleFavorite,
                            onFileAction = ::handleEntryAction
                        )
                    }
                } else {
                    if (section == FileSectionMode.ALL_FILES) {
                        item {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = categoryFilter == null,
                                    onClick = { categoryFilter = null },
                                    label = { Text("All") }
                                )
                                FileCategory.entries.forEach { cat ->
                                    FilterChip(
                                        selected = categoryFilter == cat,
                                        onClick = { categoryFilter = cat },
                                        label = { Text(cat.label) }
                                    )
                                }
                            }
                        }
                    }

                    if (breadcrumbs.size > 1) {
                        item {
                            FlowRow(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                breadcrumbs.forEachIndexed { idx, part ->
                                    if (idx > 0) {
                                        Text("/", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    val isLast = idx == breadcrumbs.lastIndex
                                    Text(
                                        text = part.name,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                                            textDecoration = if (!isLast) TextDecoration.Underline else TextDecoration.None
                                        ),
                                        color = if (isLast) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.clickable {
                                            folderId = part.id
                                            clearSelection()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (playlistsMode && activePlaylist == null) {
                        if (state.playlists.isEmpty()) {
                            item {
                                EmptyFilesState(
                                    icon = {
                                        Icon(Icons.Filled.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                                    },
                                    title = "No playlists yet",
                                    subtitle = "Create a playlist to group audio or video tracks together.",
                                    actionLabel = "New playlist",
                                    onAction = { textDialog = FileTextDialog.NewPlaylist(null) }
                                )
                            }
                        } else {
                            items(state.playlists, key = { it.id }) { pl ->
                                PlaylistRowCard(
                                    playlist = pl,
                                    onOpen = { activePlaylistId = pl.id },
                                    onPlayAll = {
                                        val byId = state.items.associateBy { it.id }
                                        val queue = pl.itemIds.mapNotNull { byId[it] }
                                        if (queue.isNotEmpty()) onOpenMediaQueue(queue, 0)
                                    },
                                    onDelete = { confirmDialog = FileConfirmDialog.DeletePlaylist(pl) }
                                )
                            }
                        }
                    } else if (foldersMode) {
                        if (childFolders.isEmpty() && visibleEntries.isEmpty()) {
                            item {
                                EmptyFilesState(
                                    icon = {
                                        Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                                    },
                                    title = "This folder is empty",
                                    subtitle = "Add files, create a subfolder, or create a text note.",
                                    actionLabel = "Add files",
                                    onAction = { onImportClick(activeFolderId ?: ROOT_FOLDER_ID) }
                                )
                            }
                        } else {
                            items(childFolders, key = { it.id }) { folder ->
                                val itemCount = state.files.count { it.folderId == folder.id }
                                val subCount = state.childFolders(folder.id).size
                                FolderRowCard(
                                    folder = folder,
                                    itemCount = itemCount,
                                    subCount = subCount,
                                    onOpen = {
                                        folderId = folder.id
                                        clearSelection()
                                    },
                                    onRename = { textDialog = FileTextDialog.RenameFolder(folder) },
                                    onDelete = { confirmDialog = FileConfirmDialog.DeleteFolder(folder) }
                                )
                            }
                        }
                    }

                    if ((!foldersMode && !playlistsMode && visibleEntries.isEmpty()) ||
                        (playlistsMode && activePlaylist != null && visibleEntries.isEmpty())
                    ) {
                        item {
                            EmptyFilesState(
                                icon = {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                                },
                                title = if (state.files.isEmpty()) "No imported files yet" else "Nothing matches",
                                subtitle = "Add media, documents, images, or archives to your local library.",
                                actionLabel = "Add files",
                                onAction = { onImportClick(activeFolderId ?: ROOT_FOLDER_ID) }
                            )
                        }
                    }

                    if (layoutMode == ViewLayoutMode.LIST) {
                        itemsIndexed(visibleEntries, key = { _, e -> "fm_${e.id}" }) { _, entry ->
                            FileEntryListTile(
                                entry = entry,
                                loadThumbnail = loadThumbnail,
                                selected = entry.id in selected,
                                selectionMode = inSelectionMode,
                                onLongPress = {
                                    selectionActive = true
                                    selected = selected + entry.id
                                },
                                onTap = {
                                    if (inSelectionMode) toggleSelect(entry.id)
                                    else onOpenFile(entry, visibleEntries)
                                },
                                onFavorite = { onToggleFavorite(entry.id) },
                                onMenuAction = { action -> handleEntryAction(entry, action) }
                            )
                        }
                    } else {
                        val chunked = visibleEntries.chunked(2)
                        items(chunked, key = { row -> row.joinToString("_") { it.id } }) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { entry ->
                                    FileEntryGridTile(
                                        entry = entry,
                                        loadThumbnail = loadThumbnail,
                                        selected = entry.id in selected,
                                        selectionMode = inSelectionMode,
                                        onLongPress = {
                                            selectionActive = true
                                            selected = selected + entry.id
                                        },
                                        onTap = {
                                            if (inSelectionMode) toggleSelect(entry.id)
                                            else onOpenFile(entry, visibleEntries)
                                        },
                                        onMenuAction = { action -> handleEntryAction(entry, action) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    when (val dlg = textDialog) {
        is FileTextDialog.NewFolder -> {
            TextPromptDialog(
                title = "New folder",
                label = "Folder name",
                onCancel = { textDialog = null },
                onSave = { name ->
                    textDialog = null
                    onCreateFolder(name, folderId ?: ROOT_FOLDER_ID)
                }
            )
        }
        is FileTextDialog.RenameFolder -> {
            TextPromptDialog(
                title = "Rename folder",
                label = "Folder name",
                initialValue = dlg.folder.name,
                onCancel = { textDialog = null },
                onSave = { name ->
                    textDialog = null
                    onRenameFolder(dlg.folder.id, name)
                }
            )
        }
        is FileTextDialog.RenameItem -> {
            TextPromptDialog(
                title = "Rename file",
                label = "File name",
                initialValue = dlg.initialBase,
                onCancel = { textDialog = null },
                onSave = { name ->
                    textDialog = null
                    onRenameItem(dlg.entry.id, name)
                }
            )
        }
        is FileTextDialog.NewPlaylist -> {
            TextPromptDialog(
                title = "New playlist",
                label = "Playlist name",
                onCancel = { textDialog = null },
                onSave = { name ->
                    textDialog = null
                    onCreatePlaylist(name, listOfNotNull(dlg.seedItemId))
                }
            )
        }
        is FileTextDialog.CompressZip -> {
            TextPromptDialog(
                title = "Create ZIP archive",
                label = "Archive name",
                initialValue = "archive.zip",
                onCancel = { textDialog = null },
                onSave = { name ->
                    textDialog = null
                    onCompressToZip(dlg.entryIds, name, folderId ?: ROOT_FOLDER_ID)
                    clearSelection()
                }
            )
        }
        null -> {}
    }

    if (showCreateTextDialog) {
        CreateTextFileDialog(
            onCancel = { showCreateTextDialog = false },
            onCreate = { name, content ->
                showCreateTextDialog = false
                onCreateTextFile(name, content, folderId ?: ROOT_FOLDER_ID)
            }
        )
    }

    when (val dlg = confirmDialog) {
        is FileConfirmDialog.DeleteFolder -> {
            ConfirmDialog(
                title = "Delete “${dlg.folder.name}”?",
                message = "Files and subfolders will move safely to the parent folder.",
                isDestructive = true,
                onCancel = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    onDeleteFolder(dlg.folder.id)
                }
            )
        }
        is FileConfirmDialog.DeleteEntry -> {
            ConfirmDialog(
                title = if (dlg.entry.isLinkedExternal) "Remove link “${dlg.entry.name}”?" else "Move “${dlg.entry.name}” to Recycle Bin?",
                message = if (dlg.entry.isLinkedExternal) {
                    "This removes the link from PD PLAYER. The original file on your device is kept."
                } else {
                    "You can restore this file from PD PLAYER's Recycle Bin or delete it permanently later."
                },
                confirmLabel = if (dlg.entry.isLinkedExternal) "Remove link" else "Move to Bin",
                isDestructive = true,
                onCancel = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    onDeleteItems(setOf(dlg.entry.id))
                }
            )
        }
        is FileConfirmDialog.DeleteSelected -> {
            val count = dlg.ids.size
            ConfirmDialog(
                title = "Move $count selected ${if (count == 1) "file" else "files"} to Recycle Bin?",
                message = "App-owned files move to Recycle Bin. External SAF links are only unlinked.",
                confirmLabel = "Move to Bin",
                isDestructive = true,
                onCancel = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    onDeleteItems(dlg.ids)
                    clearSelection()
                }
            )
        }
        is FileConfirmDialog.DeletePlaylist -> {
            ConfirmDialog(
                title = "Delete playlist “${dlg.playlist.name}”?",
                message = "Your media files will remain in the library.",
                isDestructive = true,
                onCancel = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    onDeletePlaylist(dlg.playlist.id)
                }
            )
        }
        null -> {}
    }

    moveIds?.let { ids ->
        MoveToFolderDialog(
            title = "Move to folder",
            folders = state.folders,
            folderPathProvider = { state.folderPath(it) },
            onCancel = { moveIds = null },
            onSelect = { targetFolderId ->
                moveIds = null
                onMoveItems(ids, targetFolderId)
                clearSelection()
            }
        )
    }

    copyIds?.let { ids ->
        MoveToFolderDialog(
            title = "Copy to folder",
            folders = state.folders,
            folderPathProvider = { state.folderPath(it) },
            onCancel = { copyIds = null },
            onSelect = { targetFolderId ->
                copyIds = null
                onCopyItems(ids, targetFolderId)
                clearSelection()
            }
        )
    }

    playlistTargetItemId?.let { targetId ->
        AddToPlaylistDialog(
            playlists = state.playlists,
            onCancel = { playlistTargetItemId = null },
            onSelectPlaylist = { plId ->
                playlistTargetItemId = null
                onAddToPlaylist(plId, targetId)
            },
            onCreateNew = {
                playlistTargetItemId = null
                textDialog = FileTextDialog.NewPlaylist(targetId)
            }
        )
    }

    detailsEntry?.let { entry ->
        val pathLabel = state.folderPath(entry.folderId).joinToString(" / ") { it.name }.ifBlank { "Library" }
        FileEntryDetailsSheet(
            entry = entry,
            folderPathLabel = pathLabel,
            onComputeSha256 = { onComputeSha256(entry.id) },
            onDismiss = { detailsEntry = null }
        )
    }
}

@Composable
private fun FolderRowCard(
    folder: LibraryFolder,
    itemCount: Int,
    subCount: Int,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("folder_card_${folder.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folder.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$itemCount ${if (itemCount == 1) "item" else "items"} · $subCount ${if (subCount == 1) "folder" else "folders"}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Folder actions for ${folder.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menuExpanded = false; onRename() })
                DropdownMenuItem(
                    text = { Text("Delete folder", color = MaterialTheme.colorScheme.error) },
                    onClick = { menuExpanded = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun PlaylistRowCard(
    playlist: SavedPlaylist,
    onOpen: () -> Unit,
    onPlayAll: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${playlist.itemIds.size} ${if (playlist.itemIds.size == 1) "track" else "tracks"}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (playlist.itemIds.isNotEmpty()) {
            IconButton(onClick = onPlayAll) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Play playlist", tint = MaterialTheme.colorScheme.primary)
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete playlist", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EmptyFilesState(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        icon()
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null) {
            Spacer(modifier = Modifier.height(20.dp))
            Button(onClick = onAction, shape = RoundedCornerShape(999.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(actionLabel)
            }
        }
    }
}
