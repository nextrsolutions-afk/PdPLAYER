package com.example.ui.screens

import android.graphics.Bitmap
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
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.model.FileLayoutMode
import com.example.model.FileView
import com.example.model.LibraryFolder
import com.example.model.MediaFilter
import com.example.model.MediaItem
import com.example.model.MediaSort
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SavedPlaylist
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.DetailsBottomSheet
import com.example.ui.components.MediaFilterChipRow
import com.example.ui.components.MediaGridCard
import com.example.ui.components.MediaTile
import com.example.ui.components.MediaTileAction
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.components.TextPromptDialog
import com.example.ui.theme.JetBrainsMonoFamily

private sealed class FileTextDialog {
    data object NewFolder : FileTextDialog()
    data class RenameFolder(val folder: LibraryFolder) : FileTextDialog()
    data class RenameItem(val item: MediaItem, val initialBase: String) : FileTextDialog()
    data class NewPlaylist(val seedItemId: String?) : FileTextDialog()
}

private sealed class FileConfirmDialog {
    data class DeleteFolder(val folder: LibraryFolder) : FileConfirmDialog()
    data class DeleteItem(val item: MediaItem) : FileConfirmDialog()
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
    modifier: Modifier = Modifier
) {
    var view by remember { mutableStateOf(FileView.ALL) }
    var sort by remember(state.preferences.defaultSort) { mutableStateOf(state.preferences.defaultSort) }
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
    var confirmDialog by remember { mutableStateOf<FileConfirmDialog?>(null) }
    var moveIds by remember { mutableStateOf<Set<String>?>(null) }
    var playlistTargetItemId by remember { mutableStateOf<String?>(null) }
    var detailsItem by remember { mutableStateOf<MediaItem?>(null) }

    val foldersMode = view == FileView.FOLDERS
    val playlistsMode = view == FileView.PLAYLISTS
    val activeFolderId = if (foldersMode) (folderId ?: ROOT_FOLDER_ID) else folderId
    val activeFolder = activeFolderId?.let { id -> state.folders.find { it.id == id } }
    val activePlaylist = activePlaylistId?.let { pid -> state.playlists.find { it.id == pid } }

    val inSelectionMode = selectionActive || selected.isNotEmpty()

    val visibleItems = remember(
        state.items,
        state.playlists,
        foldersMode,
        playlistsMode,
        folderId,
        activePlaylistId,
        view,
        query,
        sort,
        mediaFilter
    ) {
        val base = when {
            playlistsMode && activePlaylist != null -> {
                val byId = state.items.associateBy { it.id }
                activePlaylist.itemIds.mapNotNull { byId[it] }
            }
            playlistsMode -> emptyList()
            foldersMode -> state.itemsFor(folderId = folderId ?: ROOT_FOLDER_ID)
            folderId != null -> state.itemsFor(folderId = folderId)
            view == FileView.RECENT -> state.recentlyPlayed
            view == FileView.FAVORITES -> state.itemsFor(favoritesOnly = true)
            else -> state.itemsFor()
        }
        val filtered = base.filter { item ->
            val matchesQuery = query.isBlank() ||
                item.name.contains(query, ignoreCase = true) ||
                (item.title?.contains(query, ignoreCase = true) == true) ||
                (item.artist?.contains(query, ignoreCase = true) == true)
            val matchesFilter = when (mediaFilter) {
                MediaFilter.ALL -> true
                MediaFilter.FAVORITES -> item.favorite
                MediaFilter.RECENT -> item.lastPlayedAt != null
                MediaFilter.LOCAL -> !item.isLinkedExternal
                MediaFilter.EXTERNAL -> item.isLinkedExternal
            }
            matchesQuery && matchesFilter
        }
        when (sort) {
            MediaSort.NAME -> filtered.sortedBy { it.displayTitle.lowercase() }
            MediaSort.ADDED -> filtered.sortedByDescending { it.addedAt }
            MediaSort.SIZE -> filtered.sortedByDescending { it.sizeBytes }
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

                if (visibleItems.isNotEmpty()) {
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
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            if (layoutMode == FileLayoutMode.GRID && !playlistsMode) {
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

                    if (!foldersMode && view == FileView.ALL) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            MediaFilterChipRow(
                                selectedFilter = mediaFilter,
                                onSelectFilter = { mediaFilter = it }
                            )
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
                            val itemCount = state.items.count { it.folderId == folder.id }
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

                    if (visibleItems.isEmpty() && childFolders.isEmpty()) {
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
                                title = if (state.items.isEmpty()) "No imported files yet" else "Nothing here yet",
                                subtitle = if (state.items.isEmpty()) {
                                    "Add media to make a local library. Imported files stay inside this app."
                                } else {
                                    "Add a file or choose another section."
                                },
                                actionLabel = if (state.items.isEmpty()) "Add media" else null,
                                onAction = { onImportClick(ROOT_FOLDER_ID) }
                            )
                        }
                    }

                    gridItemsIndexed(visibleItems, key = { _, item -> "fm_grid_${item.id}" }) { idx, item ->
                        MediaGridCard(
                            item = item,
                            selected = item.id in selected,
                            selectionMode = inSelectionMode,
                            onLongPress = {
                                selectionActive = true
                                selected = selected + item.id
                            },
                            onTap = {
                                if (inSelectionMode) {
                                    toggleSelect(item.id)
                                } else {
                                    onOpenMedia(visibleItems, idx)
                                }
                            },
                            onFavorite = { onToggleFavorite(item.id) },
                            thumbnailLoader = thumbnailLoader
                        )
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

                    if (!foldersMode && !playlistsMode && view == FileView.ALL) {
                        item {
                            MediaFilterChipRow(
                                selectedFilter = mediaFilter,
                                onSelectFilter = { mediaFilter = it }
                            )
                        }
                    }

                    if (visibleItems.isNotEmpty() && ((playlistsMode && activePlaylist != null) || view == FileView.FAVORITES)) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .clickable { onOpenMedia(visibleItems, 0) }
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
                                if (visibleItems.size > 1) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                            .clickable { onOpenMedia(visibleItems.shuffled(), 0) }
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
                        if (childFolders.isEmpty() && visibleItems.isEmpty()) {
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
                                val itemCount = state.items.count { it.folderId == folder.id }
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

                    if ((!foldersMode && !playlistsMode && visibleItems.isEmpty()) ||
                        (playlistsMode && activePlaylist != null && visibleItems.isEmpty())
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
                                title = if (state.items.isEmpty()) "No imported files yet" else "Nothing here yet",
                                subtitle = if (state.items.isEmpty()) {
                                    "Add media to make a local library. Imported files stay inside this app."
                                } else {
                                    "Add a file or choose another section."
                                },
                                actionLabel = if (state.items.isEmpty()) "Add media" else null,
                                onAction = { onImportClick(ROOT_FOLDER_ID) }
                            )
                        }
                    }

                    itemsIndexed(visibleItems, key = { _, item -> "fm_${item.id}" }) { idx, item ->
                        MediaTile(
                            item = item,
                            selected = item.id in selected,
                            selectionMode = inSelectionMode,
                            thumbnailLoader = thumbnailLoader,
                            onLongPress = {
                                selectionActive = true
                                selected = selected + item.id
                            },
                            onTap = {
                                if (inSelectionMode) {
                                    toggleSelect(item.id)
                                } else {
                                    onOpenMedia(visibleItems, idx)
                                }
                            },
                            onFavorite = { onToggleFavorite(item.id) },
                            onMenuAction = { action ->
                                when (action) {
                                    MediaTileAction.DETAILS -> detailsItem = item
                                    MediaTileAction.RENAME -> {
                                        val base = item.name.substringBeforeLast('.', item.name)
                                        textDialog = FileTextDialog.RenameItem(item, base)
                                    }
                                    MediaTileAction.DUPLICATE -> onDuplicateItem(item.id)
                                    MediaTileAction.MOVE -> moveIds = setOf(item.id)
                                    MediaTileAction.ADD_TO_PLAYLIST -> playlistTargetItemId = item.id
                                    MediaTileAction.DELETE -> {
                                        if (playlistsMode && activePlaylist != null) {
                                            onRemoveFromPlaylist(activePlaylist.id, item.id)
                                        } else if (!state.preferences.confirmBeforeDelete) {
                                            onDeleteItems(setOf(item.id))
                                        } else {
                                            confirmDialog = FileConfirmDialog.DeleteItem(item)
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
                    onRenameItem(dlg.item.id, name)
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
        null -> {}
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
        is FileConfirmDialog.DeleteItem -> {
            ConfirmDialog(
                title = "Delete “${dlg.item.name}”?",
                message = if (dlg.item.isLinkedExternal) {
                    "This removes the link from PD PLAYER. The original file on your device is kept."
                } else {
                    "This removes the imported copy from PD PLAYER."
                },
                onCancel = { confirmDialog = null },
                onConfirm = {
                    confirmDialog = null
                    onDeleteItems(setOf(dlg.item.id))
                }
            )
        }
        is FileConfirmDialog.DeleteSelected -> {
            val count = dlg.ids.size
            ConfirmDialog(
                title = "Delete $count selected ${if (count == 1) "file" else "files"}?",
                message = "This removes the selected items from PD PLAYER.",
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

    detailsItem?.let { item ->
        DetailsBottomSheet(item = item, onDismiss = { detailsItem = null })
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
