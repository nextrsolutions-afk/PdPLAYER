package com.example.ui.screens

import android.content.Intent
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
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.InstalledAppsRepository
import com.example.data.LibraryState
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileLayoutMode
import com.example.model.FileSectionMode
import com.example.model.LibraryFolder
import com.example.model.MediaFilter
import com.example.model.MediaItem
import com.example.model.MediaSort
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SavedPlaylist
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.ui.FileToolsDelegate
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.CreateTextFileDialog
import com.example.ui.components.FileEntryDetailsSheet
import com.example.ui.components.FileEntryGridTile
import com.example.ui.components.FileEntryListTile
import com.example.ui.components.FileTileAction
import com.example.ui.components.MediaFilterChipRow
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.components.TextPromptDialog
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

private enum class FileUtilityDestination {
    STORAGE_DASHBOARD,
    LARGE_FILES,
    DUPLICATES,
    OLD_MEDIA,
    RECYCLE_BIN,
    INSTALLED_APPS,
    SAF_BROWSER
}

private sealed class FileTextDialog {
    data object NewFolder : FileTextDialog()
    data class RenameFolder(val folder: LibraryFolder) : FileTextDialog()
    data class RenameEntry(val entry: FileEntry, val initialBase: String) : FileTextDialog()
    data class NewPlaylist(val seedItemId: String?) : FileTextDialog()
    data class CreateZip(val entryIds: Set<String>) : FileTextDialog()
}

private sealed class FileConfirmDialog {
    data class DeleteFolder(val folder: LibraryFolder) : FileConfirmDialog()
    data class DeleteEntry(val entry: FileEntry) : FileConfirmDialog()
    data class DeleteSelected(val ids: Set<String>) : FileConfirmDialog()
    data class DeletePlaylist(val playlist: SavedPlaylist) : FileConfirmDialog()
}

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
    fileTools: FileToolsDelegate? = null,
    installedAppsRepo: InstalledAppsRepository? = null,
    onOpenFileEntry: ((FileEntry, List<FileEntry>) -> Unit)? = null,
    onCopyItems: (Set<String>, String) -> Unit = { _, _ -> },
    onCreateTextFile: (String, String, String) -> Unit = { _, _, _ -> },
    onRestoreFromRecycleBin: (Set<String>) -> Unit = {},
    onPermanentDeleteRecycleBin: (Set<String>) -> Unit = {},
    onEmptyRecycleBin: () -> Unit = {},
    onLinkExternalFolder: () -> Unit = {},
    onImportSafFile: (Uri, String) -> Unit = { _, _ -> },
    onComputeSha256: suspend (FileEntry) -> String? = { null },
    onToast: (String) -> Unit = {},
    loadFileThumbnail: (suspend (FileEntry) -> Bitmap?)? = null
) {
    val context = LocalContext.current

    var section by remember { mutableStateOf(FileSectionMode.OVERVIEW) }
    var activeUtility by remember { mutableStateOf<FileUtilityDestination?>(null) }
    var categoryFilter by remember { mutableStateOf<FileCategory?>(null) }
    var sortField by remember(state.preferences.defaultSort) {
        mutableStateOf(
            when (state.preferences.defaultSort) {
                MediaSort.NAME -> SortField.NAME
                MediaSort.ADDED -> SortField.DATE_MODIFIED
                MediaSort.SIZE -> SortField.SIZE
            }
        )
    }
    var sortDirection by remember(state.preferences.defaultSort) {
        mutableStateOf(
            if (state.preferences.defaultSort == MediaSort.NAME) SortDirection.ASC else SortDirection.DESC
        )
    }
    var layoutMode by remember(state.preferences.defaultLayout) { mutableStateOf(state.preferences.defaultLayout) }
    var mediaFilter by remember { mutableStateOf(MediaFilter.ALL) }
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

    val resolvedThumbLoader: suspend (FileEntry) -> Bitmap? = remember(loadFileThumbnail, thumbnailLoader) {
        { entry ->
            when {
                loadFileThumbnail != null -> loadFileThumbnail(entry)
                thumbnailLoader != null -> entry.toMediaItemOrNull()?.let { thumbnailLoader(it) }
                else -> null
            }
        }
    }

    val openEntry: (FileEntry, List<FileEntry>) -> Unit = { entry, listContext ->
        if (onOpenFileEntry != null) {
            onOpenFileEntry(entry, listContext)
        } else {
            val mediaQueue = listContext.mapNotNull { it.toMediaItemOrNull() }
            val idx = mediaQueue.indexOfFirst { it.id == entry.id }
            if (idx >= 0) {
                onOpenMedia(mediaQueue, idx)
            } else {
                entry.toMediaItemOrNull()?.let { onOpenMedia(listOf(it), 0) }
            }
        }
    }

    val shareEntries: (List<FileEntry>) -> Unit = { list ->
        val intent = fileTools?.buildShareIntent(list)
        if (intent != null) {
            try {
                context.startActivity(Intent.createChooser(intent, "Share files"))
            } catch (_: Exception) {
                onToast("No app available to share these files.")
            }
        } else {
            onToast("Cannot share selected file(s).")
        }
    }

    if (fileTools != null && activeUtility != null) {
        when (activeUtility) {
            FileUtilityDestination.STORAGE_DASHBOARD -> {
                val overview by fileTools.storageOverview.collectAsStateWithLifecycle()
                StorageDashboardScreen(
                    overview = overview,
                    recycleBinCount = state.recycleBin.size,
                    onRefresh = { fileTools.refreshStorageOverview() },
                    onOpenLargeFiles = { activeUtility = FileUtilityDestination.LARGE_FILES },
                    onOpenDuplicates = { activeUtility = FileUtilityDestination.DUPLICATES },
                    onOpenOldMedia = { activeUtility = FileUtilityDestination.OLD_MEDIA },
                    onOpenRecycleBin = { activeUtility = FileUtilityDestination.RECYCLE_BIN },
                    onOpenInstalledApps = { activeUtility = FileUtilityDestination.INSTALLED_APPS },
                    onOpenCategory = { cat ->
                        categoryFilter = cat
                        section = FileSectionMode.ALL_FILES
                        activeUtility = null
                    },
                    onBack = { activeUtility = null }
                )
                return
            }
            FileUtilityDestination.LARGE_FILES -> {
                val largeState by fileTools.largeFiles.collectAsStateWithLifecycle()
                LargeFilesScreen(
                    state = largeState,
                    libraryState = state,
                    loadThumbnail = fileTools::loadCandidateThumbnail,
                    onScan = { minBytes, cat -> fileTools.scanLargeFiles(minBytes, cat) },
                    onOpenCandidate = { entry -> openEntry(entry, listOf(entry)) },
                    onMoveSelected = onMoveItems,
                    onDeleteSelected = onDeleteItems,
                    onBack = { activeUtility = null }
                )
                return
            }
            FileUtilityDestination.DUPLICATES -> {
                val dupState by fileTools.duplicates.collectAsStateWithLifecycle()
                DuplicatesScreen(
                    state = dupState,
                    libraryState = state,
                    history = state.duplicateHistory,
                    loadThumbnail = fileTools::loadCandidateThumbnail,
                    onStartScan = { fileTools.startDuplicateScan() },
                    onCancelScan = { fileTools.cancelDuplicateScan() },
                    onOpenCandidate = { entry -> openEntry(entry, listOf(entry)) },
                    onDeleteSelectedCopies = onDeleteItems,
                    onBack = { activeUtility = null }
                )
                return
            }
            FileUtilityDestination.OLD_MEDIA -> {
                val oldState by fileTools.oldMedia.collectAsStateWithLifecycle()
                OldMediaScreen(
                    state = oldState,
                    libraryState = state,
                    loadThumbnail = fileTools::loadCandidateThumbnail,
                    onScan = { minDays -> fileTools.scanOldMedia(minDays) },
                    onOpenCandidate = { entry -> openEntry(entry, listOf(entry)) },
                    onMoveSelected = onMoveItems,
                    onDeleteSelected = onDeleteItems,
                    onBack = { activeUtility = null }
                )
                return
            }
            FileUtilityDestination.RECYCLE_BIN -> {
                RecycleBinScreen(
                    entries = state.recycleBin,
                    onRestore = onRestoreFromRecycleBin,
                    onDeletePermanently = onPermanentDeleteRecycleBin,
                    onEmptyBin = onEmptyRecycleBin,
                    onBack = { activeUtility = null }
                )
                return
            }
            FileUtilityDestination.INSTALLED_APPS -> {
                if (installedAppsRepo != null) {
                    val appsState by fileTools.installedApps.collectAsStateWithLifecycle()
                    InstalledAppsScreen(
                        state = appsState,
                        installedAppsRepo = installedAppsRepo,
                        onRefresh = { fileTools.loadInstalledApps() },
                        onToast = onToast,
                        onBack = { activeUtility = null }
                    )
                    return
                } else {
                    activeUtility = null
                }
            }
            FileUtilityDestination.SAF_BROWSER -> {
                val safState by fileTools.safBrowser.collectAsStateWithLifecycle()
                SafBrowserScreen(
                    state = safState,
                    onNavigateInto = { fileTools.navigateSafInto(it) },
                    onNavigateBreadcrumb = { fileTools.navigateSafToBreadcrumb(it) },
                    onRefresh = { fileTools.refreshCurrentSafDirectory() },
                    onCreateSubfolder = { fileTools.createSafSubfolder(it) },
                    onRenameNode = { node, newName -> fileTools.renameSafNode(node, newName) },
                    onDeleteNode = { node -> fileTools.deleteSafNode(node) },
                    onImportToLibrary = { uri -> onImportSafFile(uri, ROOT_FOLDER_ID) },
                    onClose = {
                        fileTools.closeSafBrowser()
                        activeUtility = null
                    }
                )
                return
            }
            null -> {}
        }
    }

    LaunchedEffect(section, state.files.size, state.recycleBin.size) {
        if (section == FileSectionMode.OVERVIEW && fileTools != null) {
            fileTools.refreshStorageOverview()
        }
    }

    val effectiveSection = if (searching && section == FileSectionMode.OVERVIEW) FileSectionMode.ALL_FILES else section
    val overviewMode = effectiveSection == FileSectionMode.OVERVIEW
    val foldersMode = effectiveSection == FileSectionMode.FOLDERS
    val playlistsMode = effectiveSection == FileSectionMode.PLAYLISTS
    val activeFolderId = if (foldersMode) (folderId ?: ROOT_FOLDER_ID) else folderId
    val activeFolder = activeFolderId?.let { id -> state.folders.find { it.id == id } }
    val activePlaylist = activePlaylistId?.let { pid -> state.playlists.find { it.id == pid } }

    val inSelectionMode = selectionActive || selected.isNotEmpty()

    val visibleEntries = remember(
        state.files,
        state.playlists,
        effectiveSection,
        foldersMode,
        playlistsMode,
        folderId,
        activePlaylistId,
        query,
        sortField,
        sortDirection,
        mediaFilter,
        categoryFilter
    ) {
        val base = when {
            playlistsMode && activePlaylist != null -> {
                val byId = state.files.associateBy { it.id }
                activePlaylist.itemIds.mapNotNull { byId[it] }
            }
            playlistsMode -> emptyList()
            foldersMode -> state.filesFor(folderId = folderId ?: ROOT_FOLDER_ID)
            folderId != null -> state.filesFor(folderId = folderId)
            effectiveSection == FileSectionMode.RECENT -> state.filesFor(recentOnly = true)
            effectiveSection == FileSectionMode.FAVORITES -> state.filesFor(favoritesOnly = true)
            else -> state.filesFor(category = categoryFilter)
        }
        val filtered = base.filter { entry ->
            val matchesQuery = query.isBlank() ||
                entry.name.contains(query, ignoreCase = true) ||
                (entry.title?.contains(query, ignoreCase = true) == true) ||
                (entry.artist?.contains(query, ignoreCase = true) == true)
            val matchesFilter = when (mediaFilter) {
                MediaFilter.ALL -> true
                MediaFilter.FAVORITES -> entry.favorite
                MediaFilter.RECENT -> entry.lastOpenedAt != null
                MediaFilter.LOCAL -> !entry.isLinkedExternal
                MediaFilter.EXTERNAL -> entry.isLinkedExternal
            }
            matchesQuery && matchesFilter
        }
        val comparator: Comparator<FileEntry> = when (sortField) {
            SortField.NAME -> compareBy { it.name.lowercase(Locale.ROOT) }
            SortField.DATE_MODIFIED -> compareBy { it.modifiedAt.takeIf { m -> m > 0L } ?: it.addedAt }
            SortField.SIZE -> compareBy { it.sizeBytes }
            SortField.TYPE -> compareBy<FileEntry> { it.category.label }.thenBy { it.name.lowercase(Locale.ROOT) }
        }
        if (sortDirection == SortDirection.ASC) {
            filtered.sortedWith(comparator)
        } else {
            filtered.sortedWith(comparator.reversed())
        }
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

    fun goBackFolder() {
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

    val canNavigateUp = (folderId != null && folderId != ROOT_FOLDER_ID) || (playlistsMode && activePlaylistId != null)
    BackHandler(enabled = inSelectionMode || canNavigateUp) {
        if (inSelectionMode) {
            clearSelection()
        } else {
            goBackFolder()
        }
    }

    val heading = when {
        inSelectionMode -> "${selected.size} selected"
        playlistsMode && activePlaylist != null -> activePlaylist.name
        activeFolder != null -> activeFolder.name
        else -> "File manager"
    }

    val storageOverviewState = fileTools?.storageOverview?.collectAsStateWithLifecycle()?.value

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
                targetState = searching,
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
                IconButton(
                    onClick = { if (selected.isNotEmpty()) copyIds = selected },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("files_copy_selected_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "Copy selected",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(
                    onClick = { if (selected.isNotEmpty()) moveIds = selected },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.testTag("files_move_selected_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DriveFileMove,
                        contentDescription = "Move selected",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                if (fileTools != null) {
                    IconButton(
                        onClick = { if (selected.isNotEmpty()) textDialog = FileTextDialog.CreateZip(selected) },
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.testTag("files_zip_selected_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderZip,
                            contentDescription = "Compress to ZIP",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    IconButton(
                        onClick = {
                            val entries = state.files.filter { it.id in selected }
                            shareEntries(entries)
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
            } else {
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

                if (!overviewMode && visibleEntries.isNotEmpty()) {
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
                } else if (!overviewMode && fileTools != null) {
                    IconButton(
                        onClick = { showCreateTextDialog = true },
                        modifier = Modifier.testTag("files_new_text_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NoteAdd,
                            contentDescription = "New text file",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

                if (!overviewMode && !playlistsMode) {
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
                            SortField.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.label,
                                            color = if (sortField == option) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            fontWeight = if (sortField == option) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        if (sortField == option) {
                                            sortDirection = if (sortDirection == SortDirection.ASC) {
                                                SortDirection.DESC
                                            } else {
                                                SortDirection.ASC
                                            }
                                        } else {
                                            sortField = option
                                            sortDirection = if (option == SortField.NAME) SortDirection.ASC else SortDirection.DESC
                                        }
                                        sortMenuExpanded = false
                                    }
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Order: ${sortDirection.label}",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                onClick = {
                                    sortDirection = if (sortDirection == SortDirection.ASC) {
                                        SortDirection.DESC
                                    } else {
                                        SortDirection.ASC
                                    }
                                    sortMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { onImportClick(activeFolderId ?: ROOT_FOLDER_ID) },
                    modifier = Modifier.testTag("files_add_media_button")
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
            if (!overviewMode && layoutMode == FileLayoutMode.GRID && !playlistsMode) {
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
                            FileSectionTabsRow(
                                currentSection = section,
                                onSelectSection = { next ->
                                    section = next
                                    folderId = if (next == FileSectionMode.FOLDERS) ROOT_FOLDER_ID else null
                                    if (next != FileSectionMode.ALL_FILES) categoryFilter = null
                                    activePlaylistId = null
                                    clearSelection()
                                }
                            )
                        }
                    }

                    if (!foldersMode && effectiveSection == FileSectionMode.ALL_FILES) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FileCategoryFilterRow(
                                    selected = categoryFilter,
                                    onSelect = { categoryFilter = it }
                                )
                                MediaFilterChipRow(
                                    selectedFilter = mediaFilter,
                                    onSelectFilter = { mediaFilter = it }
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

                    if (visibleEntries.isEmpty() && childFolders.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            EmptyFilesState(
                                icon = {
                                    Icon(
                                        imageVector = if (effectiveSection == FileSectionMode.FAVORITES) Icons.Filled.Favorite else Icons.Filled.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(56.dp)
                                    )
                                },
                                title = if (state.files.isEmpty()) "No imported files yet" else "Nothing here yet",
                                subtitle = if (state.files.isEmpty()) {
                                    "Add videos, audio, photos, PDFs, or archives to build your library."
                                } else {
                                    "Add a file or choose another section."
                                },
                                actionLabel = if (state.files.isEmpty()) "Add files" else null,
                                onAction = { onImportClick(ROOT_FOLDER_ID) }
                            )
                        }
                    }

                    gridItemsIndexed(visibleEntries, key = { _, entry -> "fm_grid_${entry.id}" }) { _, entry ->
                        Box(modifier = Modifier.testTag("media_grid_card_${entry.id}")) {
                            FileEntryGridTile(
                                entry = entry,
                                loadThumbnail = resolvedThumbLoader,
                                selected = entry.id in selected,
                                selectionMode = inSelectionMode,
                                onLongPress = {
                                    selectionActive = true
                                    selected = selected + entry.id
                                },
                                onTap = {
                                    if (inSelectionMode) {
                                        toggleSelect(entry.id)
                                    } else {
                                        openEntry(entry, visibleEntries)
                                    }
                                },
                                onMenuAction = { action ->
                                    when (action) {
                                        FileTileAction.DETAILS -> detailsEntry = entry
                                        FileTileAction.SHARE -> shareEntries(listOf(entry))
                                        FileTileAction.RENAME -> {
                                            val base = entry.name.substringBeforeLast('.', entry.name)
                                            textDialog = FileTextDialog.RenameEntry(entry, base)
                                        }
                                        FileTileAction.COPY -> copyIds = setOf(entry.id)
                                        FileTileAction.MOVE -> moveIds = setOf(entry.id)
                                        FileTileAction.DUPLICATE -> onDuplicateItem(entry.id)
                                        FileTileAction.COMPRESS_ZIP -> textDialog = FileTextDialog.CreateZip(setOf(entry.id))
                                        FileTileAction.ADD_TO_PLAYLIST -> playlistTargetItemId = entry.id
                                        FileTileAction.DELETE -> {
                                            if (!state.preferences.confirmBeforeDelete) {
                                                onDeleteItems(setOf(entry.id))
                                            } else {
                                                confirmDialog = FileConfirmDialog.DeleteEntry(entry)
                                            }
                                        }
                                    }
                                }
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
                            FileSectionTabsRow(
                                currentSection = section,
                                onSelectSection = { next ->
                                    section = next
                                    folderId = if (next == FileSectionMode.FOLDERS) ROOT_FOLDER_ID else null
                                    if (next != FileSectionMode.ALL_FILES) categoryFilter = null
                                    activePlaylistId = null
                                    clearSelection()
                                }
                            )
                        }
                    }

                    if (overviewMode) {
                        item {
                            FileManagerOverviewContent(
                                state = state,
                                storageOverview = storageOverviewState,
                                loadThumbnail = resolvedThumbLoader,
                                onSelectCategory = { cat ->
                                    categoryFilter = cat
                                    section = FileSectionMode.ALL_FILES
                                },
                                onOpenLibraryRoot = {
                                    section = FileSectionMode.FOLDERS
                                    folderId = ROOT_FOLDER_ID
                                },
                                onOpenStorageDashboard = { activeUtility = FileUtilityDestination.STORAGE_DASHBOARD },
                                onOpenLargeFiles = { activeUtility = FileUtilityDestination.LARGE_FILES },
                                onOpenDuplicates = { activeUtility = FileUtilityDestination.DUPLICATES },
                                onOpenOldMedia = { activeUtility = FileUtilityDestination.OLD_MEDIA },
                                onOpenRecycleBin = { activeUtility = FileUtilityDestination.RECYCLE_BIN },
                                onOpenInstalledApps = { activeUtility = FileUtilityDestination.INSTALLED_APPS },
                                onOpenSafFolder = { treeUri, label ->
                                    if (fileTools != null) {
                                        fileTools.openSafFolder(treeUri, label)
                                        activeUtility = FileUtilityDestination.SAF_BROWSER
                                    }
                                },
                                onLinkExternalFolder = onLinkExternalFolder,
                                onOpenFile = { entry -> openEntry(entry, state.recentlyAddedFiles) },
                                onToggleFavorite = onToggleFavorite,
                                onFileAction = { entry, action ->
                                    when (action) {
                                        FileTileAction.DETAILS -> detailsEntry = entry
                                        FileTileAction.SHARE -> shareEntries(listOf(entry))
                                        FileTileAction.RENAME -> {
                                            val base = entry.name.substringBeforeLast('.', entry.name)
                                            textDialog = FileTextDialog.RenameEntry(entry, base)
                                        }
                                        FileTileAction.COPY -> copyIds = setOf(entry.id)
                                        FileTileAction.MOVE -> moveIds = setOf(entry.id)
                                        FileTileAction.DUPLICATE -> onDuplicateItem(entry.id)
                                        FileTileAction.COMPRESS_ZIP -> textDialog = FileTextDialog.CreateZip(setOf(entry.id))
                                        FileTileAction.ADD_TO_PLAYLIST -> playlistTargetItemId = entry.id
                                        FileTileAction.DELETE -> {
                                            if (!state.preferences.confirmBeforeDelete) {
                                                onDeleteItems(setOf(entry.id))
                                            } else {
                                                confirmDialog = FileConfirmDialog.DeleteEntry(entry)
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    } else {
                        if (!foldersMode && !playlistsMode && effectiveSection == FileSectionMode.ALL_FILES) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FileCategoryFilterRow(
                                        selected = categoryFilter,
                                        onSelect = { categoryFilter = it }
                                    )
                                    MediaFilterChipRow(
                                        selectedFilter = mediaFilter,
                                        onSelectFilter = { mediaFilter = it }
                                    )
                                }
                            }
                        }

                        val playableVisible = visibleEntries.mapNotNull { it.toMediaItemOrNull() }
                        if (playableVisible.isNotEmpty() && ((playlistsMode && activePlaylist != null) || effectiveSection == FileSectionMode.FAVORITES)) {
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer)
                                            .clickable { onOpenMedia(playableVisible, 0) }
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
                                    if (playableVisible.size > 1) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                                .clickable { onOpenMedia(playableVisible.shuffled(), 0) }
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
                                        subtitle = "Add files or create a folder to organize your library.",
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
                                        Icon(
                                            imageVector = if (effectiveSection == FileSectionMode.FAVORITES) Icons.Filled.Favorite else Icons.Filled.FolderOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(56.dp)
                                        )
                                    },
                                    title = if (state.files.isEmpty()) "No imported files yet" else "Nothing here yet",
                                    subtitle = if (state.files.isEmpty()) {
                                        "Add videos, audio, photos, PDFs, or archives to build your library."
                                    } else {
                                        "Add a file or choose another section."
                                    },
                                    actionLabel = if (state.files.isEmpty()) "Add files" else null,
                                    onAction = { onImportClick(ROOT_FOLDER_ID) }
                                )
                            }
                        }

                        itemsIndexed(visibleEntries, key = { _, entry -> "fm_${entry.id}" }) { _, entry ->
                            Box(modifier = Modifier.testTag("media_tile_${entry.id}")) {
                                FileEntryListTile(
                                    entry = entry,
                                    loadThumbnail = resolvedThumbLoader,
                                    selected = entry.id in selected,
                                    selectionMode = inSelectionMode,
                                    onLongPress = {
                                        selectionActive = true
                                        selected = selected + entry.id
                                    },
                                    onTap = {
                                        if (inSelectionMode) {
                                            toggleSelect(entry.id)
                                        } else {
                                            openEntry(entry, visibleEntries)
                                        }
                                    },
                                    onFavorite = { onToggleFavorite(entry.id) },
                                    onMenuAction = { action ->
                                        when (action) {
                                            FileTileAction.DETAILS -> detailsEntry = entry
                                            FileTileAction.SHARE -> shareEntries(listOf(entry))
                                            FileTileAction.RENAME -> {
                                                val base = entry.name.substringBeforeLast('.', entry.name)
                                                textDialog = FileTextDialog.RenameEntry(entry, base)
                                            }
                                            FileTileAction.COPY -> copyIds = setOf(entry.id)
                                            FileTileAction.MOVE -> moveIds = setOf(entry.id)
                                            FileTileAction.DUPLICATE -> onDuplicateItem(entry.id)
                                            FileTileAction.COMPRESS_ZIP -> textDialog = FileTextDialog.CreateZip(setOf(entry.id))
                                            FileTileAction.ADD_TO_PLAYLIST -> playlistTargetItemId = entry.id
                                            FileTileAction.DELETE -> {
                                                if (playlistsMode && activePlaylist != null) {
                                                    onRemoveFromPlaylist(activePlaylist.id, entry.id)
                                                } else if (!state.preferences.confirmBeforeDelete) {
                                                    onDeleteItems(setOf(entry.id))
                                                } else {
                                                    confirmDialog = FileConfirmDialog.DeleteEntry(entry)
                                                }
                                            }
                                        }
                                    }
                                )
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
        is FileTextDialog.CreateZip -> {
            TextPromptDialog(
                title = "Create ZIP archive",
                label = "Archive name",
                initialValue = "archive_${System.currentTimeMillis() % 10000}",
                onCancel = { textDialog = null },
                onSave = { zipName ->
                    textDialog = null
                    fileTools?.createZipInLibrary(
                        entryIds = dlg.entryIds,
                        zipName = zipName,
                        targetFolderId = activeFolderId ?: ROOT_FOLDER_ID
                    )
                    clearSelection()
                }
            )
        }
        null -> {}
    }

    if (showCreateTextDialog) {
        CreateTextFileDialog(
            onCancel = { showCreateTextDialog = false },
            onCreate = { fileName, content ->
                showCreateTextDialog = false
                onCreateTextFile(fileName, content, activeFolderId ?: ROOT_FOLDER_ID)
            }
        )
    }

    when (val dlg = confirmDialog) {
        is FileConfirmDialog.DeleteFolder -> {
            ConfirmDialog(
                title = "Delete “${dlg.folder.name}”?",
                message = "Items and subfolders will move to the parent folder. Duplicate filenames are safely preserved.",
                onCancel = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    onDeleteFolder(dlg.folder.id)
                }
            )
        }
        is FileConfirmDialog.DeleteEntry -> {
            ConfirmDialog(
                title = if (dlg.entry.isLinkedExternal) "Unlink “${dlg.entry.name}”?" else "Move “${dlg.entry.name}” to Recycle Bin?",
                message = if (dlg.entry.isLinkedExternal) {
                    "This removes the link from PD PLAYER. The original file on your device is kept."
                } else {
                    "You can restore or permanently delete this file later from the Recycle Bin."
                },
                confirmLabel = if (dlg.entry.isLinkedExternal) "Unlink" else "Move to Bin",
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
                message = "Local library files move to the Recycle Bin where you can restore them anytime. External links are unlinked safely.",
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
        val folderPathLabel = state.folderPath(entry.folderId).joinToString(" / ") { it.name }.ifBlank { "Library" }
        FileEntryDetailsSheet(
            entry = entry,
            folderPathLabel = folderPathLabel,
            onComputeSha256 = { onComputeSha256(entry) },
            onDismiss = { detailsEntry = null }
        )
    }
}

private fun FileSectionMode.legacyTestTagSuffix(): String = when (this) {
    FileSectionMode.OVERVIEW -> "overview"
    FileSectionMode.ALL_FILES -> "all"
    FileSectionMode.FOLDERS -> "folders"
    FileSectionMode.RECENT -> "recent"
    FileSectionMode.FAVORITES -> "favorites"
    FileSectionMode.PLAYLISTS -> "playlists"
}

@Composable
private fun FileSectionTabsRow(
    currentSection: FileSectionMode,
    onSelectSection: (FileSectionMode) -> Unit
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
        FileSectionMode.entries.forEach { tab ->
            val active = currentSection == tab
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surface
                    )
                    .clickable { onSelectSection(tab) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("file_view_tab_${tab.legacyTestTagSuffix()}")
            ) {
                Text(
                    text = tab.label,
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

@Composable
private fun FileCategoryFilterRow(
    selected: FileCategory?,
    onSelect: (FileCategory?) -> Unit
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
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
