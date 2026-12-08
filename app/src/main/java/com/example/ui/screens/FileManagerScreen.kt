package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import com.example.model.DeviceCollectionFilter
import com.example.model.DocumentSubType
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileLayoutMode
import com.example.model.FileTypeRegistry
import com.example.model.FileView
import com.example.model.LibraryFolder
import com.example.model.MediaFilter
import com.example.model.MediaItem
import com.example.model.MediaSort
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SavedPlaylist
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.model.StorageOverview
import com.example.ui.DeviceFilesUiState
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.CreateTextFileDialog
import com.example.ui.components.DetailsBottomSheet
import com.example.ui.components.DeviceScanProgressBanner
import com.example.ui.components.FileEntryDetailsSheet
import com.example.ui.components.FileEntryGridTile
import com.example.ui.components.FileEntryListTile
import com.example.ui.components.FileTileAction
import com.example.ui.components.MediaFilterChipRow
import com.example.ui.components.MediaGridCard
import com.example.ui.components.MediaTile
import com.example.ui.components.MediaTileAction
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.components.StoragePermissionBannerCard
import com.example.ui.components.TextPromptDialog
import com.example.ui.theme.JetBrainsMonoFamily
import java.io.File

private sealed class FileTextDialog {
    data object NewFolder : FileTextDialog()
    data class RenameFolder(val folder: LibraryFolder) : FileTextDialog()
    data class RenameEntry(val entry: FileEntry, val initialBase: String) : FileTextDialog()
    data class NewPlaylist(val seedItemId: String?) : FileTextDialog()
    data class CompressZip(val ids: Set<String>, val defaultName: String) : FileTextDialog()
}

private sealed class FileConfirmDialog {
    data class DeleteFolder(val folder: LibraryFolder) : FileConfirmDialog()
    data class DeleteEntry(val entry: FileEntry) : FileConfirmDialog()
    data class DeleteSelected(val ids: Set<String>) : FileConfirmDialog()
    data class DeletePlaylist(val playlist: SavedPlaylist) : FileConfirmDialog()
}

private data class FolderTransferRequest(
    val ids: Set<String>,
    val copyMode: Boolean
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FileManagerScreen(
    state: LibraryState,
    onImportClick: (String) -> Unit,
    onOpenMedia: (List<MediaItem>, Int) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onCreateFolder: (String, String) -> Unit,
    onRenameFolder: (String, String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onRenameItem: (String, String) -> Unit,
    onDuplicateItem: (String) -> Unit,
    onMoveItems: (Set<String>, String) -> Unit,
    onDeleteItems: (Set<String>) -> Unit,
    onCreatePlaylist: (String, List<String>) -> Unit,
    onAddToPlaylist: (String, String) -> Unit,
    onRemoveFromPlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    thumbnailLoader: (suspend (MediaItem) -> Bitmap?)? = null,
    modifier: Modifier = Modifier,
    storageOverview: StorageOverview? = null,
    loadEntryThumbnail: (suspend (FileEntry) -> Bitmap?)? = null,
    requestedCategoryFilter: FileCategory? = null,
    onClearRequestedCategory: () -> Unit = {},
    onOpenFile: ((FileEntry) -> Unit)? = null,
    onCopyItems: ((Set<String>, String) -> Unit)? = null,
    onCreateTextFile: ((String, String, String) -> Unit)? = null,
    onShareFiles: ((List<FileEntry>) -> Unit)? = null,
    onCompressZip: ((Set<String>, String, String) -> Unit)? = null,
    onComputeSha256: (suspend (FileEntry) -> String?)? = null,
    onOpenStorageDashboard: (() -> Unit)? = null,
    onOpenLargeFiles: (() -> Unit)? = null,
    onOpenDuplicates: (() -> Unit)? = null,
    onOpenOldMedia: (() -> Unit)? = null,
    onOpenRecycleBin: (() -> Unit)? = null,
    onOpenInstalledApps: (() -> Unit)? = null,
    onOpenSafFolder: ((Uri, String) -> Unit)? = null,
    onLinkExternalFolder: (() -> Unit)? = null,
    deviceFilesState: DeviceFilesUiState? = null,
    onDeviceQueryChanged: ((DeviceCollectionFilter, String, SortField, SortDirection, Boolean, Boolean) -> Unit)? = null,
    onLoadMoreDeviceFiles: (() -> Unit)? = null,
    onRequestStoragePermission: (() -> Unit)? = null,
    onTriggerDeviceScan: (() -> Unit)? = null,
    onCancelDeviceScan: (() -> Unit)? = null,
    onOpenDeviceBrowser: ((String?) -> Unit)? = null,
    requestedCollectionFilter: DeviceCollectionFilter? = null,
    onClearRequestedCollection: () -> Unit = {}
) {
    var view by remember { mutableStateOf(FileView.ALL) }
    var sort by remember(state.preferences.defaultSort) { mutableStateOf(state.preferences.defaultSort) }
    var deviceSortField by remember { mutableStateOf(SortField.DATE_MODIFIED) }
    var deviceSortDirection by remember { mutableStateOf(SortDirection.DESC) }
    var layoutMode by remember(state.preferences.defaultLayout) { mutableStateOf(state.preferences.defaultLayout) }
    var mediaFilter by remember { mutableStateOf(MediaFilter.ALL) }
    var categoryFilter by remember { mutableStateOf<FileCategory?>(null) }
    var deviceCollection by remember { mutableStateOf(DeviceCollectionFilter.ALL) }
    var showOverview by remember { mutableStateOf(false) }
    var folderId by remember { mutableStateOf<String?>(null) }
    var activePlaylistId by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionActive by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    var textDialog by remember { mutableStateOf<FileTextDialog?>(null) }
    var confirmDialog by remember { mutableStateOf<FileConfirmDialog?>(null) }
    var transferRequest by remember { mutableStateOf<FolderTransferRequest?>(null) }
    var showNewTextFileDialog by remember { mutableStateOf(false) }
    var playlistTargetItemId by remember { mutableStateOf<String?>(null) }
    var detailsEntry by remember { mutableStateOf<FileEntry?>(null) }

    LaunchedEffect(requestedCategoryFilter) {
        if (requestedCategoryFilter != null) {
            showOverview = false
            view = FileView.ALL
            folderId = null
            activePlaylistId = null
            categoryFilter = requestedCategoryFilter
            deviceCollection = when (requestedCategoryFilter) {
                FileCategory.VIDEO -> DeviceCollectionFilter.VIDEOS
                FileCategory.IMAGE -> DeviceCollectionFilter.IMAGES
                FileCategory.AUDIO -> DeviceCollectionFilter.AUDIO
                FileCategory.ARCHIVE -> DeviceCollectionFilter.ARCHIVES
                FileCategory.APK -> DeviceCollectionFilter.APK
                FileCategory.OTHER -> DeviceCollectionFilter.OTHER
                FileCategory.DOCUMENT -> DeviceCollectionFilter.ALL
            }
            onClearRequestedCategory()
        }
    }

    LaunchedEffect(requestedCollectionFilter) {
        if (requestedCollectionFilter != null) {
            showOverview = false
            view = FileView.ALL
            folderId = null
            activePlaylistId = null
            categoryFilter = null
            deviceCollection = requestedCollectionFilter
            onClearRequestedCollection()
        }
    }

    val toolsEnabled = onOpenStorageDashboard != null
    val foldersMode = !showOverview && view == FileView.FOLDERS
    val playlistsMode = !showOverview && view == FileView.PLAYLISTS
    val activeFolderId = if (foldersMode) (folderId ?: ROOT_FOLDER_ID) else folderId
    val activeFolder = activeFolderId?.let { id -> state.folders.find { it.id == id } }
    val activePlaylist = activePlaylistId?.let { pid -> state.playlists.find { it.id == pid } }

    val deviceIndexActive = state.permissionStatus.isGranted && onDeviceQueryChanged != null && deviceFilesState != null
    val effectiveCollection = remember(deviceCollection, categoryFilter) {
        if (deviceCollection != DeviceCollectionFilter.ALL) deviceCollection
        else when (categoryFilter) {
            FileCategory.VIDEO -> DeviceCollectionFilter.VIDEOS
            FileCategory.IMAGE -> DeviceCollectionFilter.IMAGES
            FileCategory.AUDIO -> DeviceCollectionFilter.AUDIO
            FileCategory.ARCHIVE -> DeviceCollectionFilter.ARCHIVES
            FileCategory.APK -> DeviceCollectionFilter.APK
            FileCategory.OTHER -> DeviceCollectionFilter.OTHER
            FileCategory.DOCUMENT, null -> DeviceCollectionFilter.ALL
        }
    }

    LaunchedEffect(
        deviceIndexActive,
        effectiveCollection,
        categoryFilter,
        query,
        deviceSortField,
        deviceSortDirection,
        view,
        mediaFilter
    ) {
        if (deviceIndexActive && !foldersMode && !playlistsMode) {
            onDeviceQueryChanged?.invoke(
                effectiveCollection,
                query,
                deviceSortField,
                deviceSortDirection,
                view == FileView.FAVORITES || mediaFilter == MediaFilter.FAVORITES,
                view == FileView.RECENT || mediaFilter == MediaFilter.RECENT
            )
        }
    }

    val inSelectionMode = selectionActive || selected.isNotEmpty()

    val effectiveEntryThumbLoader: suspend (FileEntry) -> Bitmap? = remember(loadEntryThumbnail, thumbnailLoader) {
        { entry ->
            when {
                loadEntryThumbnail != null -> loadEntryThumbnail(entry)
                thumbnailLoader != null -> entry.toMediaItemOrNull()?.let { thumbnailLoader(it) }
                else -> null
            }
        }
    }

    val visibleEntries = remember(
        state.files,
        state.items,
        state.playlists,
        deviceFilesState?.items,
        deviceIndexActive,
        foldersMode,
        playlistsMode,
        folderId,
        activePlaylistId,
        view,
        query,
        sort,
        mediaFilter,
        categoryFilter,
        effectiveCollection
    ) {
        val base = when {
            playlistsMode && activePlaylist != null -> {
                val byId = state.effectiveFiles.associateBy { it.id }
                activePlaylist.itemIds.mapNotNull { byId[it] }
            }
            playlistsMode -> emptyList()
            foldersMode -> state.filesFor(folderId = folderId ?: ROOT_FOLDER_ID)
            folderId != null -> state.filesFor(folderId = folderId)
            view == FileView.RECENT -> state.filesFor(recentOnly = true)
            view == FileView.FAVORITES -> state.filesFor(favoritesOnly = true)
            else -> state.filesFor()
        }
        val filteredLocal = base.filter { entry ->
            val matchesQuery = query.isBlank() ||
                entry.name.contains(query, ignoreCase = true) ||
                (entry.title?.contains(query, ignoreCase = true) == true) ||
                (entry.artist?.contains(query, ignoreCase = true) == true)
            val matchesMediaFilter = when (mediaFilter) {
                MediaFilter.ALL -> true
                MediaFilter.FAVORITES -> entry.favorite
                MediaFilter.RECENT -> entry.lastOpenedAt != null
                MediaFilter.LOCAL -> !entry.isLinkedExternal && !entry.isDeviceFile
                MediaFilter.EXTERNAL -> entry.isLinkedExternal || entry.isDeviceFile
            }
            val matchesCategory = categoryFilter == null || entry.category == categoryFilter
            val matchesCollection = when (effectiveCollection) {
                DeviceCollectionFilter.ALL -> true
                DeviceCollectionFilter.VIDEOS -> entry.category == FileCategory.VIDEO
                DeviceCollectionFilter.IMAGES -> entry.category == FileCategory.IMAGE
                DeviceCollectionFilter.AUDIO -> entry.category == FileCategory.AUDIO
                DeviceCollectionFilter.PDF -> FileTypeRegistry.documentSubTypeOf(entry.name) == DocumentSubType.PDF
                DeviceCollectionFilter.WORD -> FileTypeRegistry.documentSubTypeOf(entry.name) == DocumentSubType.WORD
                DeviceCollectionFilter.EXCEL -> FileTypeRegistry.documentSubTypeOf(entry.name) == DocumentSubType.EXCEL
                DeviceCollectionFilter.POWERPOINT -> FileTypeRegistry.documentSubTypeOf(entry.name) == DocumentSubType.POWERPOINT
                DeviceCollectionFilter.TEXT -> FileTypeRegistry.documentSubTypeOf(entry.name) == DocumentSubType.TEXT
                DeviceCollectionFilter.ARCHIVES -> entry.category == FileCategory.ARCHIVE
                DeviceCollectionFilter.APK -> entry.category == FileCategory.APK
                DeviceCollectionFilter.OTHER -> entry.category == FileCategory.OTHER
                DeviceCollectionFilter.DOWNLOADS -> entry.isDownload
                DeviceCollectionFilter.RECENT -> entry.modifiedAt >= System.currentTimeMillis() - 7L * 24L * 3600_000L
                DeviceCollectionFilter.LARGE -> entry.sizeBytes >= 10L * 1024L * 1024L
            }
            matchesQuery && matchesMediaFilter && matchesCategory && matchesCollection
        }
        val sortedLocal = when (sort) {
            MediaSort.NAME -> filteredLocal.sortedBy { (it.title ?: it.name).lowercase() }
            MediaSort.ADDED -> filteredLocal.sortedByDescending { it.addedAt }
            MediaSort.SIZE -> filteredLocal.sortedByDescending { it.sizeBytes }
        }
        if (deviceIndexActive && !foldersMode && !playlistsMode && folderId == null && mediaFilter != MediaFilter.LOCAL) {
            val deviceList = deviceFilesState!!.items.filter { entry ->
                categoryFilter == null || entry.category == categoryFilter
            }
            (deviceList + sortedLocal).distinctBy { it.externalPath ?: it.id }
        } else {
            sortedLocal
        }
    }

    val visibleMediaQueue = remember(visibleEntries) {
        visibleEntries.mapNotNull { it.toMediaItemOrNull() }
    }

    val childFolders = if (foldersMode) {
        state.childFolders(activeFolderId ?: ROOT_FOLDER_ID)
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

    fun openEntry(entry: FileEntry) {
        val mediaItem = entry.toMediaItemOrNull()
        if (mediaItem != null) {
            val idx = visibleMediaQueue.indexOfFirst { it.id == entry.id }
            if (idx >= 0) {
                onOpenMedia(visibleMediaQueue, idx)
            } else {
                onOpenMedia(listOf(mediaItem), 0)
            }
        } else if (onOpenFile != null) {
            onOpenFile(entry)
        } else {
            detailsEntry = entry
        }
    }

    fun handleEntryMenuAction(entry: FileEntry, action: FileTileAction) {
        when (action) {
            FileTileAction.DETAILS -> detailsEntry = entry
            FileTileAction.SHARE -> onShareFiles?.invoke(listOf(entry))
            FileTileAction.RENAME -> {
                val base = entry.name.substringBeforeLast('.', entry.name)
                textDialog = FileTextDialog.RenameEntry(entry, base)
            }
            FileTileAction.COPY -> {
                if (entry.isDeviceFile && onOpenDeviceBrowser != null) {
                    onOpenDeviceBrowser(File(entry.externalPath!!).parent)
                } else {
                    transferRequest = FolderTransferRequest(setOf(entry.id), copyMode = true)
                }
            }
            FileTileAction.MOVE -> {
                if (entry.isDeviceFile && onOpenDeviceBrowser != null) {
                    onOpenDeviceBrowser(File(entry.externalPath!!).parent)
                } else {
                    transferRequest = FolderTransferRequest(setOf(entry.id), copyMode = false)
                }
            }
            FileTileAction.DUPLICATE -> {
                if (!entry.isDeviceFile) onDuplicateItem(entry.id)
            }
            FileTileAction.COMPRESS_ZIP -> {
                val base = entry.name.substringBeforeLast('.', entry.name)
                textDialog = FileTextDialog.CompressZip(setOf(entry.id), "$base.zip")
            }
            FileTileAction.ADD_TO_PLAYLIST -> playlistTargetItemId = entry.id
            FileTileAction.DELETE -> {
                if (playlistsMode && activePlaylist != null) {
                    onRemoveFromPlaylist(activePlaylist.id, entry.id)
                } else if (!state.preferences.confirmBeforeDelete && !entry.isDeviceFile) {
                    onDeleteItems(setOf(entry.id))
                } else {
                    confirmDialog = FileConfirmDialog.DeleteEntry(entry)
                }
            }
        }
    }

    fun handleMediaMenuAction(item: MediaItem, entry: FileEntry, action: MediaTileAction) {
        when (action) {
            MediaTileAction.DETAILS -> detailsEntry = entry
            MediaTileAction.RENAME -> {
                val base = item.name.substringBeforeLast('.', item.name)
                textDialog = FileTextDialog.RenameEntry(entry, base)
            }
            MediaTileAction.DUPLICATE -> {
                if (!entry.isDeviceFile) onDuplicateItem(item.id)
            }
            MediaTileAction.MOVE -> {
                if (entry.isDeviceFile && onOpenDeviceBrowser != null) {
                    onOpenDeviceBrowser(File(entry.externalPath!!).parent)
                } else {
                    transferRequest = FolderTransferRequest(setOf(item.id), copyMode = false)
                }
            }
            MediaTileAction.ADD_TO_PLAYLIST -> playlistTargetItemId = item.id
            MediaTileAction.DELETE -> {
                if (playlistsMode && activePlaylist != null) {
                    onRemoveFromPlaylist(activePlaylist.id, item.id)
                } else if (!state.preferences.confirmBeforeDelete && !entry.isDeviceFile) {
                    onDeleteItems(setOf(item.id))
                } else {
                    confirmDialog = FileConfirmDialog.DeleteEntry(entry)
                }
            }
        }
    }

    fun goBackFolder() {
        if (showOverview) {
            showOverview = false
            return
        }
        if (playlistsMode && activePlaylistId != null) {
            activePlaylistId = null
            clearSelection()
            return
        }
        val currentId = folderId ?: ROOT_FOLDER_ID
        if (currentId == ROOT_FOLDER_ID) {
            folderId = null
            clearSelection()
            return
        }
        val current = state.folders.find { it.id == currentId }
        folderId = current?.parentId ?: ROOT_FOLDER_ID
        clearSelection()
    }

    val canNavigateUp = showOverview ||
        (folderId != null && folderId != ROOT_FOLDER_ID) ||
        (playlistsMode && activePlaylistId != null)
    BackHandler(enabled = inSelectionMode || canNavigateUp) {
        if (inSelectionMode) {
            clearSelection()
        } else {
            goBackFolder()
        }
    }

    val heading = when {
        inSelectionMode -> "${selected.size} selected"
        showOverview -> "Storage & tools"
        playlistsMode && activePlaylist != null -> activePlaylist.name
        activeFolder != null -> activeFolder.name
        else -> "File manager"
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canNavigateUp) {
                IconButton(
                    onClick = { goBackFolder() },
                    modifier = Modifier.testTag("files_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            } else if (inSelectionMode) {
                IconButton(
                    onClick = { clearSelection() },
                    modifier = Modifier.testTag("files_cancel_selection_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Cancel selection",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            AnimatedContent(
                targetState = searching && !showOverview,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "files_header_search",
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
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
                                        text = "Search files",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                inner()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("files_search_input")
                    )
                } else {
                    Text(
                        text = heading,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (inSelectionMode) {
                if (onShareFiles != null) {
                    IconButton(
                        onClick = {
                            val entries = visibleEntries.filter { it.id in selected }
                            if (entries.isNotEmpty()) onShareFiles(entries)
                        },
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.testTag("files_share_selected_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = "Share selected",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                if (onCopyItems != null) {
                    IconButton(
                        onClick = {
                            if (selected.isNotEmpty()) {
                                transferRequest = FolderTransferRequest(selected, copyMode = true)
                            }
                        },
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.testTag("files_copy_selected_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = "Copy selected",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                if (onCompressZip != null) {
                    IconButton(
                        onClick = {
                            if (selected.isNotEmpty()) {
                                textDialog = FileTextDialog.CompressZip(selected, "archive.zip")
                            }
                        },
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.testTag("files_zip_selected_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderZip,
                            contentDescription = "Compress to ZIP",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                IconButton(
                    onClick = {
                        if (selected.isNotEmpty()) {
                            transferRequest = FolderTransferRequest(selected, copyMode = false)
                        }
                    },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("files_move_selected_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DriveFileMove,
                        contentDescription = "Move selected",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(
                    onClick = {
                        if (selected.isNotEmpty()) {
                            confirmDialog = FileConfirmDialog.DeleteSelected(selected)
                        }
                    },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("files_delete_selected_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete selected",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            } else if (!showOverview) {
                IconButton(
                    onClick = {
                        searching = !searching
                        if (!searching) query = ""
                    },
                    modifier = Modifier.testTag("files_search_button")
                ) {
                    Icon(
                        imageVector = if (searching) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (searching) "Close search" else "Search",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                if (visibleEntries.isNotEmpty()) {
                    IconButton(
                        onClick = { selectionActive = true },
                        modifier = Modifier.testTag("files_select_mode_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckBox,
                            contentDescription = "Select files",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

                if (foldersMode) {
                    IconButton(
                        onClick = { textDialog = FileTextDialog.NewFolder },
                        modifier = Modifier.testTag("files_new_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CreateNewFolder,
                            contentDescription = "New folder",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                } else if (playlistsMode && activePlaylist == null) {
                    IconButton(
                        onClick = { textDialog = FileTextDialog.NewPlaylist(null) },
                        modifier = Modifier.testTag("files_new_playlist_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "New playlist",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

                IconButton(
                    onClick = {
                        layoutMode = if (layoutMode == FileLayoutMode.LIST) FileLayoutMode.GRID else FileLayoutMode.LIST
                    },
                    modifier = Modifier.testTag("files_layout_button")
                ) {
                    Icon(
                        imageVector = if (layoutMode == FileLayoutMode.LIST) {
                            Icons.Filled.GridView
                        } else {
                            Icons.AutoMirrored.Filled.ViewList
                        },
                        contentDescription = if (layoutMode == FileLayoutMode.LIST) "Switch to grid" else "Switch to list",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                Box {
                    IconButton(
                        onClick = { sortMenuExpanded = true },
                        modifier = Modifier.testTag("files_sort_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SwapVert,
                            contentDescription = "Sort files",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        if (deviceIndexActive) {
                            SortField.entries.forEach { field ->
                                val active = deviceSortField == field
                                DropdownMenuItem(
                                    text = {
                                        val suffix = if (active) {
                                            if (deviceSortDirection == SortDirection.ASC) " (Asc)" else " (Desc)"
                                        } else ""
                                        Text(
                                            text = "${field.label}$suffix",
                                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        val nextDir = if (active) {
                                            if (deviceSortDirection == SortDirection.ASC) SortDirection.DESC else SortDirection.ASC
                                        } else {
                                            if (field == SortField.SIZE || field == SortField.DATE_MODIFIED) SortDirection.DESC else SortDirection.ASC
                                        }
                                        deviceSortField = field
                                        deviceSortDirection = nextDir
                                        sort = when (field) {
                                            SortField.NAME, SortField.TYPE -> MediaSort.NAME
                                            SortField.DATE_MODIFIED -> MediaSort.ADDED
                                            SortField.SIZE -> MediaSort.SIZE
                                        }
                                        sortMenuExpanded = false
                                    }
                                )
                            }
                        } else {
                            MediaSort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.label,
                                            color = if (sort == option) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            fontWeight = if (sort == option) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        sort = option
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
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Add media",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            } else {
                IconButton(
                    onClick = { onImportClick(ROOT_FOLDER_ID) },
                    modifier = Modifier.testTag("files_overview_add_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Add files",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            if (showOverview && toolsEnabled) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 840.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                ) {
                    item {
                        FileManagerOverviewContent(
                            state = state,
                            storageOverview = storageOverview,
                            loadThumbnail = effectiveEntryThumbLoader,
                            onSelectCategory = { cat ->
                                categoryFilter = cat
                                deviceCollection = when (cat) {
                                    FileCategory.VIDEO -> DeviceCollectionFilter.VIDEOS
                                    FileCategory.IMAGE -> DeviceCollectionFilter.IMAGES
                                    FileCategory.AUDIO -> DeviceCollectionFilter.AUDIO
                                    FileCategory.ARCHIVE -> DeviceCollectionFilter.ARCHIVES
                                    FileCategory.APK -> DeviceCollectionFilter.APK
                                    FileCategory.OTHER -> DeviceCollectionFilter.OTHER
                                    FileCategory.DOCUMENT -> DeviceCollectionFilter.ALL
                                }
                                view = FileView.ALL
                                folderId = null
                                activePlaylistId = null
                                showOverview = false
                            },
                            onOpenLibraryRoot = {
                                view = FileView.FOLDERS
                                folderId = ROOT_FOLDER_ID
                                activePlaylistId = null
                                showOverview = false
                            },
                            onOpenStorageDashboard = { onOpenStorageDashboard?.invoke() },
                            onOpenLargeFiles = { onOpenLargeFiles?.invoke() },
                            onOpenDuplicates = { onOpenDuplicates?.invoke() },
                            onOpenOldMedia = { onOpenOldMedia?.invoke() },
                            onOpenRecycleBin = { onOpenRecycleBin?.invoke() },
                            onOpenInstalledApps = { onOpenInstalledApps?.invoke() },
                            onOpenSafFolder = { uri, label -> onOpenSafFolder?.invoke(uri, label) },
                            onLinkExternalFolder = { onLinkExternalFolder?.invoke() },
                            onOpenFile = { entry -> openEntry(entry) },
                            onToggleFavorite = onToggleFavorite,
                            onFileAction = { entry, action -> handleEntryMenuAction(entry, action) },
                            onRequestStoragePermission = onRequestStoragePermission,
                            onTriggerDeviceScan = onTriggerDeviceScan,
                            onCancelDeviceScan = onCancelDeviceScan,
                            onSelectCollection = { collection ->
                                categoryFilter = null
                                deviceCollection = collection
                                view = FileView.ALL
                                folderId = null
                                activePlaylistId = null
                                showOverview = false
                            },
                            onOpenDeviceDirectory = onOpenDeviceBrowser
                        )
                    }
                }
            } else if (layoutMode == FileLayoutMode.GRID && !playlistsMode) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 168.dp),
                    modifier = Modifier
                        .widthIn(max = 960.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if ((folderId == null || folderId == ROOT_FOLDER_ID) && !searching) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            FileViewTabsRow(
                                currentView = view,
                                onSelectView = { tabView ->
                                    view = tabView
                                    folderId = if (tabView == FileView.FOLDERS) ROOT_FOLDER_ID else null
                                    activePlaylistId = null
                                    clearSelection()
                                }
                            )
                        }
                    }

                    if (toolsEnabled && view == FileView.ALL && folderId == null && !searching) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            QuickToolsStrip(
                                recycleBinCount = state.recycleBin.size,
                                showNewNote = onCreateTextFile != null,
                                showBrowseDevice = state.permissionStatus.isGranted && onOpenDeviceBrowser != null,
                                onOpenOverview = { showOverview = true },
                                onOpenDeviceBrowser = { onOpenDeviceBrowser?.invoke(null) },
                                onOpenStorageDashboard = { onOpenStorageDashboard?.invoke() },
                                onOpenRecycleBin = onOpenRecycleBin,
                                onCreateNote = { showNewTextFileDialog = true }
                            )
                        }
                    }

                    if (toolsEnabled && !foldersMode && folderId == null && !searching && view == FileView.ALL) {
                        if (!state.permissionStatus.isGranted && onRequestStoragePermission != null) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                StoragePermissionBannerCard(
                                    status = state.permissionStatus,
                                    onRequestPermission = onRequestStoragePermission
                                )
                            }
                        } else if (state.deviceScanState.isScanning && onTriggerDeviceScan != null) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                DeviceScanProgressBanner(
                                    scanState = state.deviceScanState,
                                    onCancel = { onCancelDeviceScan?.invoke() },
                                    onRefresh = onTriggerDeviceScan
                                )
                            }
                        }
                    }

                    if (!foldersMode && view == FileView.ALL) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            MediaFilterChipRow(
                                selectedFilter = mediaFilter,
                                onSelectFilter = { mediaFilter = it }
                            )
                        }
                        if (deviceIndexActive) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                DeviceCollectionChipRow(
                                    selected = effectiveCollection,
                                    onSelect = { col ->
                                        deviceCollection = col
                                        categoryFilter = null
                                    }
                                )
                            }
                        } else if (toolsEnabled) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                FileCategoryChipRow(
                                    selected = categoryFilter,
                                    onSelect = { categoryFilter = it }
                                )
                            }
                        }
                    }

                    if (breadcrumbs.size > 1) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            BreadcrumbsBar(
                                breadcrumbs = breadcrumbs,
                                onSelectFolder = {
                                    folderId = it
                                    clearSelection()
                                }
                            )
                        }
                    }

                    if (foldersMode) {
                        gridItems(
                            items = childFolders,
                            key = { "g_folder_${it.id}" },
                            span = { GridItemSpan(maxLineSpan) }
                        ) { folder ->
                            val itemCount = state.effectiveFiles.count { it.folderId == folder.id }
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

                    if (visibleEntries.isEmpty() && childFolders.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            EmptyFilesState(
                                icon = {
                                    Icon(
                                        imageVector = if (view == FileView.FAVORITES) Icons.Filled.Favorite else Icons.Filled.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(56.dp)
                                    )
                                },
                                title = if (state.effectiveFiles.isEmpty()) "No imported files yet" else "Nothing here yet",
                                subtitle = if (state.effectiveFiles.isEmpty()) {
                                    "Add media or documents to make a local library. Imported files stay inside this app."
                                } else {
                                    "Add a file or choose another section."
                                },
                                actionLabel = if (state.effectiveFiles.isEmpty()) "Add files" else null,
                                onAction = { onImportClick(ROOT_FOLDER_ID) }
                            )
                        }
                    }

                    gridItemsIndexed(visibleEntries, key = { _, entry -> "fm_grid_${entry.id}" }) { _, entry ->
                        val mediaItem = entry.toMediaItemOrNull()
                        if (mediaItem != null) {
                            MediaGridCard(
                                item = mediaItem,
                                selected = entry.id in selected,
                                selectionMode = inSelectionMode,
                                onLongPress = {
                                    selectionActive = true
                                    selected = selected + entry.id
                                },
                                onTap = {
                                    if (inSelectionMode) toggleSelect(entry.id) else openEntry(entry)
                                },
                                onFavorite = { onToggleFavorite(entry.id) },
                                thumbnailLoader = thumbnailLoader
                            )
                        } else {
                            FileEntryGridTile(
                                entry = entry,
                                loadThumbnail = effectiveEntryThumbLoader,
                                selected = entry.id in selected,
                                selectionMode = inSelectionMode,
                                onLongPress = {
                                    selectionActive = true
                                    selected = selected + entry.id
                                },
                                onTap = {
                                    if (inSelectionMode) toggleSelect(entry.id) else openEntry(entry)
                                },
                                onMenuAction = { action -> handleEntryMenuAction(entry, action) }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 840.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if ((folderId == null || folderId == ROOT_FOLDER_ID) && activePlaylistId == null && !searching) {
                        item {
                            FileViewTabsRow(
                                currentView = view,
                                onSelectView = { tabView ->
                                    view = tabView
                                    folderId = if (tabView == FileView.FOLDERS) ROOT_FOLDER_ID else null
                                    activePlaylistId = null
                                    clearSelection()
                                }
                            )
                        }
                    }

                    if (toolsEnabled && view == FileView.ALL && folderId == null && !searching) {
                        item {
                            QuickToolsStrip(
                                recycleBinCount = state.recycleBin.size,
                                showNewNote = onCreateTextFile != null,
                                showBrowseDevice = state.permissionStatus.isGranted && onOpenDeviceBrowser != null,
                                onOpenOverview = { showOverview = true },
                                onOpenDeviceBrowser = { onOpenDeviceBrowser?.invoke(null) },
                                onOpenStorageDashboard = { onOpenStorageDashboard?.invoke() },
                                onOpenRecycleBin = onOpenRecycleBin,
                                onCreateNote = { showNewTextFileDialog = true }
                            )
                        }
                    }

                    if (toolsEnabled && !foldersMode && !playlistsMode && folderId == null && !searching && view == FileView.ALL) {
                        if (!state.permissionStatus.isGranted && onRequestStoragePermission != null) {
                            item {
                                StoragePermissionBannerCard(
                                    status = state.permissionStatus,
                                    onRequestPermission = onRequestStoragePermission
                                )
                            }
                        } else if (state.deviceScanState.isScanning && onTriggerDeviceScan != null) {
                            item {
                                DeviceScanProgressBanner(
                                    scanState = state.deviceScanState,
                                    onCancel = { onCancelDeviceScan?.invoke() },
                                    onRefresh = onTriggerDeviceScan
                                )
                            }
                        }
                    }

                    if (!foldersMode && !playlistsMode && view == FileView.ALL) {
                        item {
                            MediaFilterChipRow(
                                selectedFilter = mediaFilter,
                                onSelectFilter = { mediaFilter = it }
                            )
                        }
                        if (deviceIndexActive) {
                            item {
                                DeviceCollectionChipRow(
                                    selected = effectiveCollection,
                                    onSelect = { col ->
                                        deviceCollection = col
                                        categoryFilter = null
                                    }
                                )
                            }
                        } else if (toolsEnabled) {
                            item {
                                FileCategoryChipRow(
                                    selected = categoryFilter,
                                    onSelect = { categoryFilter = it }
                                )
                            }
                        }
                    }

                    if (visibleMediaQueue.isNotEmpty() && ((playlistsMode && activePlaylist != null) || view == FileView.FAVORITES)) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .clickable { onOpenMedia(visibleMediaQueue, 0) }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Play all",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (visibleMediaQueue.size > 1) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                            .clickable { onOpenMedia(visibleMediaQueue.shuffled(), 0) }
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Shuffle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Shuffle",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (breadcrumbs.size > 1) {
                        item {
                            BreadcrumbsBar(
                                breadcrumbs = breadcrumbs,
                                onSelectFolder = {
                                    folderId = it
                                    clearSelection()
                                }
                            )
                        }
                    }

                    if (playlistsMode && activePlaylist == null) {
                        if (state.playlists.isEmpty()) {
                            item {
                                EmptyFilesState(
                                    icon = {
                                        Icon(
                                            Icons.Filled.QueueMusic,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(56.dp)
                                        )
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
                                        if (queue.isNotEmpty()) onOpenMedia(queue, 0)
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
                                        Icon(
                                            Icons.Filled.FolderOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(56.dp)
                                        )
                                    },
                                    title = "This folder is empty",
                                    subtitle = "Add media or create a folder to organize your library.",
                                    actionLabel = "Add media",
                                    onAction = { onImportClick(activeFolderId ?: ROOT_FOLDER_ID) }
                                )
                            }
                        } else {
                            items(childFolders, key = { it.id }) { folder ->
                                val itemCount = state.effectiveFiles.count { it.folderId == folder.id }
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
                                    Icon(
                                        imageVector = if (view == FileView.FAVORITES) Icons.Filled.Favorite else Icons.Filled.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(56.dp)
                                    )
                                },
                                title = if (state.effectiveFiles.isEmpty()) "No imported files yet" else "Nothing here yet",
                                subtitle = if (state.effectiveFiles.isEmpty()) {
                                    "Add media or documents to make a local library. Imported files stay inside this app."
                                } else {
                                    "Add a file or choose another section."
                                },
                                actionLabel = if (state.effectiveFiles.isEmpty()) "Add media" else null,
                                onAction = { onImportClick(ROOT_FOLDER_ID) }
                            )
                        }
                    }

                    itemsIndexed(visibleEntries, key = { _, entry -> "fm_${entry.id}" }) { _, entry ->
                        val mediaItem = entry.toMediaItemOrNull()
                        if (mediaItem != null) {
                            MediaTile(
                                item = mediaItem,
                                selected = entry.id in selected,
                                selectionMode = inSelectionMode,
                                thumbnailLoader = thumbnailLoader,
                                onLongPress = {
                                    selectionActive = true
                                    selected = selected + entry.id
                                },
                                onTap = {
                                    if (inSelectionMode) toggleSelect(entry.id) else openEntry(entry)
                                },
                                onFavorite = { onToggleFavorite(entry.id) },
                                onMenuAction = { action -> handleMediaMenuAction(mediaItem, entry, action) }
                            )
                        } else {
                            FileEntryListTile(
                                entry = entry,
                                loadThumbnail = effectiveEntryThumbLoader,
                                selected = entry.id in selected,
                                selectionMode = inSelectionMode,
                                onLongPress = {
                                    selectionActive = true
                                    selected = selected + entry.id
                                },
                                onTap = {
                                    if (inSelectionMode) toggleSelect(entry.id) else openEntry(entry)
                                },
                                onFavorite = { onToggleFavorite(entry.id) },
                                onMenuAction = { action -> handleEntryMenuAction(entry, action) }
                            )
                        }
                    }

                    if (deviceIndexActive && !foldersMode && !playlistsMode && deviceFilesState?.hasMore == true && onLoadMoreDeviceFiles != null) {
                        item {
                            LaunchedEffect(deviceFilesState.items.size) {
                                onLoadMoreDeviceFiles()
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Button(onClick = onLoadMoreDeviceFiles) {
                                    val remaining = (deviceFilesState.totalCount - deviceFilesState.items.size).coerceAtLeast(0)
                                    Text("Load more ($remaining remaining)")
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
        is FileTextDialog.RenameEntry -> {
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
                label = "Archive file name",
                initialValue = dlg.defaultName,
                onCancel = { textDialog = null },
                onSave = { name ->
                    textDialog = null
                    onCompressZip?.invoke(dlg.ids, name, activeFolderId ?: ROOT_FOLDER_ID)
                    clearSelection()
                }
            )
        }
        null -> {}
    }

    if (showNewTextFileDialog && onCreateTextFile != null) {
        CreateTextFileDialog(
            onCancel = { showNewTextFileDialog = false },
            onCreate = { fileName, content ->
                showNewTextFileDialog = false
                onCreateTextFile(fileName, content, activeFolderId ?: ROOT_FOLDER_ID)
            }
        )
    }

    when (val dlg = confirmDialog) {
        is FileConfirmDialog.DeleteFolder -> {
            ConfirmDialog(
                title = "Delete “${dlg.folder.name}”?",
                message = "Items and subfolders will move to the parent folder. Duplicate folder names will get a suffix.",
                onCancel = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    onDeleteFolder(dlg.folder.id)
                }
            )
        }
        is FileConfirmDialog.DeleteEntry -> {
            ConfirmDialog(
                title = "Delete “${dlg.entry.name}”?",
                message = when {
                    dlg.entry.isDeviceFile -> "This permanently deletes the file from your device shared storage. This cannot be undone."
                    dlg.entry.isLinkedExternal -> "This removes the link from PD PLAYER. The original file on your device is kept."
                    else -> "This moves the file to Recycle Bin where you can restore or permanently delete it."
                },
                isDestructive = dlg.entry.isDeviceFile,
                confirmLabel = if (dlg.entry.isDeviceFile) "Delete permanently" else "Delete",
                onCancel = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    onDeleteItems(setOf(dlg.entry.id))
                }
            )
        }
        is FileConfirmDialog.DeleteSelected -> {
            val count = dlg.ids.size
            val hasDeviceSelected = visibleEntries.any { it.id in dlg.ids && it.isDeviceFile }
            ConfirmDialog(
                title = "Delete $count selected ${if (count == 1) "file" else "files"}?",
                message = if (hasDeviceSelected) {
                    "Selected device storage files will be permanently deleted, while imported library files move to Recycle Bin."
                } else {
                    "Imported files will move to Recycle Bin."
                },
                isDestructive = hasDeviceSelected,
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
                onCancel = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    onDeletePlaylist(dlg.playlist.id)
                }
            )
        }
        null -> {}
    }

    transferRequest?.let { req ->
        MoveToFolderDialog(
            title = if (req.copyMode) "Copy to folder" else "Move to folder",
            folders = state.folders,
            folderPathProvider = { state.folderPath(it) },
            onCancel = { transferRequest = null },
            onSelect = { targetFolderId ->
                transferRequest = null
                if (req.copyMode) {
                    onCopyItems?.invoke(req.ids, targetFolderId)
                } else {
                    onMoveItems(req.ids, targetFolderId)
                }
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
        val mediaItem = entry.toMediaItemOrNull()
        if (mediaItem != null && onComputeSha256 == null) {
            DetailsBottomSheet(item = mediaItem, onDismiss = { detailsEntry = null })
        } else if (onComputeSha256 != null) {
            val folderLabel = entry.externalPath?.let { File(it).parent }
                ?: state.folderPath(entry.folderId).joinToString(" / ") { it.name }.ifEmpty { "Library" }
            FileEntryDetailsSheet(
                entry = entry,
                folderPathLabel = folderLabel,
                onComputeSha256 = { onComputeSha256(entry) },
                onDismiss = { detailsEntry = null }
            )
        } else if (mediaItem != null) {
            DetailsBottomSheet(item = mediaItem, onDismiss = { detailsEntry = null })
        }
    }
}

@Composable
private fun QuickToolsStrip(
    recycleBinCount: Int,
    showNewNote: Boolean,
    showBrowseDevice: Boolean = false,
    onOpenOverview: () -> Unit,
    onOpenDeviceBrowser: () -> Unit = {},
    onOpenStorageDashboard: () -> Unit,
    onOpenRecycleBin: (() -> Unit)?,
    onCreateNote: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .clickable(onClick = onOpenOverview)
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .testTag("files_overview_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Storage,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Overview & Tools",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (showBrowseDevice) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenDeviceBrowser)
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("files_browse_device_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "Browse device folders",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(999.dp))
                .clickable(onClick = onOpenStorageDashboard)
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .testTag("files_storage_dashboard_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Storage,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "Storage dashboard",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (onOpenRecycleBin != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenRecycleBin)
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("files_recycle_bin_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = if (recycleBinCount > 0) "Recycle Bin ($recycleBinCount)" else "Recycle Bin",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        if (showNewNote) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(999.dp))
                    .clickable(onClick = onCreateNote)
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("files_new_text_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.NoteAdd,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "New text file",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun DeviceCollectionChipRow(
    selected: DeviceCollectionFilter,
    onSelect: (DeviceCollectionFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DeviceCollectionFilter.entries.forEach { col ->
            FilterChip(
                selected = selected == col,
                onClick = {
                    onSelect(if (selected == col && col != DeviceCollectionFilter.ALL) DeviceCollectionFilter.ALL else col)
                },
                label = { Text(col.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
private fun FileCategoryChipRow(
    selected: FileCategory?,
    onSelect: (FileCategory?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text("All types") },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.primary
            )
        )
        FileCategory.entries.forEach { cat ->
            FilterChip(
                selected = selected == cat,
                onClick = { onSelect(if (selected == cat) null else cat) },
                label = { Text(cat.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
private fun FileViewTabsRow(
    currentView: FileView,
    onSelectView: (FileView) -> Unit
) {
    Row(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FileView.entries.forEach { tabView ->
            val active = currentView == tabView
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surface
                    )
                    .clickable { onSelectView(tabView) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("file_view_tab_${tabView.name.lowercase()}")
            ) {
                Text(
                    text = tabView.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BreadcrumbsBar(
    breadcrumbs: List<LibraryFolder>,
    onSelectFolder: (String) -> Unit
) {
    FlowRow(
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        breadcrumbs.forEachIndexed { idx, part ->
            if (idx > 0) {
                Text(
                    text = "/",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val isLast = idx == breadcrumbs.lastIndex
            Text(
                text = part.name,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                    textDecoration = if (!isLast) TextDecoration.Underline else TextDecoration.None
                ),
                color = if (isLast) {
                    MaterialTheme.colorScheme.onBackground
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.clickable { onSelectFolder(part.id) }
            )
        }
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
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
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
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = "Folder actions for ${folder.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                    text = { Text("Delete folder", color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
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
            Icon(
                imageVector = Icons.Filled.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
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
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play playlist",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "Delete playlist",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
            .padding(horizontal = 24.dp, vertical = 56.dp),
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
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(999.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(actionLabel)
            }
        }
    }
}
