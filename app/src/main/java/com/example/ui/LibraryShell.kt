package com.example.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import com.example.data.LibraryState
import com.example.model.FileCategory
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.ROOT_FOLDER_ID
import com.example.model.ThemeMode
import com.example.ui.components.ImportBottomSheet
import com.example.ui.components.ImportingProgressDialog
import com.example.ui.components.SkeletonListPlaceholder
import com.example.ui.screens.AppsManagerScreen
import com.example.ui.screens.CategoryFilesScreen
import com.example.ui.screens.FileManagerScreen
import com.example.ui.screens.FilePreviewDialog
import com.example.ui.screens.GlobalSearchScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ManageStorageScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.RecycleBinScreen
import com.example.ui.screens.SettingsScreen

enum class LibraryTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("Home", Icons.Filled.Home, Icons.Outlined.Home),
    MY_FILES("My Files", Icons.Filled.FolderOpen, Icons.Outlined.FolderOpen),
    MEDIA("Media", Icons.Filled.Movie, Icons.Outlined.Movie),
    DOCUMENTS("Docs", Icons.Filled.Description, Icons.Outlined.Description),
    APPS("Apps", Icons.Filled.Android, Icons.Outlined.Android),
    SETTINGS("Settings", Icons.Filled.Tune, Icons.Outlined.Tune)
}

sealed interface DashboardSubRoute {
    data class Category(val category: FileCategory) : DashboardSubRoute
    data object ManageStorage : DashboardSubRoute
    data object RecycleBin : DashboardSubRoute
    data object Search : DashboardSubRoute

    fun encode(): String = when (this) {
        is Category -> "category:${category.name}"
        ManageStorage -> "manage_storage"
        RecycleBin -> "recycle_bin"
        Search -> "search"
    }

    companion object {
        fun decode(raw: String?): DashboardSubRoute? {
            if (raw.isNullOrBlank()) return null
            return when {
                raw.startsWith("category:") -> {
                    val catName = raw.removePrefix("category:")
                    runCatching { Category(FileCategory.valueOf(catName)) }.getOrNull()
                }
                raw == "manage_storage" -> ManageStorage
                raw == "recycle_bin" -> RecycleBin
                raw == "search" -> Search
                else -> null
            }
        }
    }
}

@Composable
fun LibraryShell(
    viewModel: LibraryViewModel,
    isInPipMode: Boolean,
    onLaunchFilePicker: (String) -> Unit,
    onLaunchFolderCopyPicker: (String) -> Unit,
    onLaunchLinkExternalFolder: () -> Unit,
    onLaunchSubtitlePicker: () -> Unit,
    onEnterPip: () -> Unit
) {
    val state by viewModel.libraryState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val controller by viewModel.controllerFlow.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()

    LibraryShellContent(
        state = state,
        playerState = playerState,
        controller = controller,
        toastMessage = toastMessage,
        importing = importing,
        isInPipMode = isInPipMode,
        onClearToast = { viewModel.clearToast() },
        onOpenPlayer = { q, idx -> viewModel.openPlayer(q, idx) },
        onReopenPlayerIfActive = { viewModel.reopenPlayerIfActive() },
        onClosePlayer = { stopPlayback -> viewModel.closePlayer(stopPlayback) },
        onTogglePlayPause = { viewModel.togglePlayPause() },
        onSeekTo = { viewModel.seekTo(it) },
        onStepQueue = { viewModel.stepQueue(it) },
        onJumpToQueueIndex = { viewModel.jumpToQueueIndex(it) },
        onSetSpeed = { viewModel.setPlaybackSpeed(it) },
        onToggleShuffle = { viewModel.toggleShuffle() },
        onCycleRepeat = { viewModel.cycleRepeatMode() },
        onSelectAudioTrack = { viewModel.selectAudioTrack(it) },
        onSelectEmbeddedSubtitle = { viewModel.selectEmbeddedSubtitleTrack(it) },
        onPickExternalSubtitle = onLaunchSubtitlePicker,
        onDisableSubtitles = { viewModel.disableSubtitles() },
        onEnterPip = onEnterPip,
        onRetryPlayback = { viewModel.retryCurrentPlayback() },
        onToggleFavorite = { viewModel.toggleFavorite(it) },
        onCreateFolder = { name, parentId -> viewModel.createFolder(name, parentId) },
        onRenameFolder = { id, name -> viewModel.renameFolder(id, name) },
        onDeleteFolder = { id -> viewModel.deleteFolder(id) },
        onRenameItem = { id, name -> viewModel.renameItem(id, name) },
        onDuplicateItem = { id -> viewModel.duplicateItem(id) },
        onMoveItems = { ids, folderId -> viewModel.moveItems(ids, folderId) },
        onDeleteItems = { ids -> viewModel.deleteItems(ids) },
        onRestoreTrash = { ids -> viewModel.restoreFromTrash(ids) },
        onPermanentDelete = { ids -> viewModel.permanentlyDeleteItems(ids) },
        onEmptyTrash = { viewModel.emptyTrash() },
        onRunStorageScan = { viewModel.runStorageScan() },
        onCreatePlaylist = { name, ids -> viewModel.createPlaylist(name, ids) },
        onAddToPlaylist = { plId, itemId -> viewModel.addToPlaylist(plId, itemId) },
        onRemoveFromPlaylist = { plId, itemId -> viewModel.removeFromPlaylist(plId, itemId) },
        onDeletePlaylist = { plId -> viewModel.deletePlaylist(plId) },
        onSetThemeMode = { viewModel.setThemeMode(it) },
        onSyncLinkedFolders = { viewModel.syncLinkedFolders() },
        onUnlinkFolder = { viewModel.unlinkExternalFolder(it) },
        onLaunchFilePicker = onLaunchFilePicker,
        onLaunchFolderCopyPicker = onLaunchFolderCopyPicker,
        onLaunchLinkExternalFolder = onLaunchLinkExternalFolder
    )
}

@Composable
fun LibraryShellContent(
    state: LibraryState,
    playerState: PlayerUiState = PlayerUiState(),
    controller: MediaController? = null,
    toastMessage: String? = null,
    importing: Boolean = false,
    isInPipMode: Boolean = false,
    onClearToast: () -> Unit = {},
    onOpenPlayer: (List<MediaItem>, Int) -> Unit = { _, _ -> },
    onReopenPlayerIfActive: () -> Unit = {},
    onClosePlayer: (Boolean) -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onStepQueue: (Int) -> Unit = {},
    onJumpToQueueIndex: (Int) -> Unit = {},
    onSetSpeed: (Float) -> Unit = {},
    onToggleShuffle: () -> Unit = {},
    onCycleRepeat: () -> Unit = {},
    onSelectAudioTrack: (MediaTrackOption) -> Unit = {},
    onSelectEmbeddedSubtitle: (MediaTrackOption) -> Unit = {},
    onPickExternalSubtitle: () -> Unit = {},
    onDisableSubtitles: () -> Unit = {},
    onEnterPip: () -> Unit = {},
    onRetryPlayback: () -> Unit = {},
    onToggleFavorite: (String) -> Unit = {},
    onCreateFolder: (String, String) -> Unit = { _, _ -> },
    onRenameFolder: (String, String) -> Unit = { _, _ -> },
    onDeleteFolder: (String) -> Unit = {},
    onRenameItem: (String, String) -> Unit = { _, _ -> },
    onDuplicateItem: (String) -> Unit = {},
    onMoveItems: (Set<String>, String) -> Unit = { _, _ -> },
    onDeleteItems: (Set<String>) -> Unit = {},
    onRestoreTrash: (Set<String>) -> Unit = {},
    onPermanentDelete: (Set<String>) -> Unit = {},
    onEmptyTrash: () -> Unit = {},
    onRunStorageScan: () -> Unit = {},
    onCreatePlaylist: (String, List<String>) -> Unit = { _, _ -> },
    onAddToPlaylist: (String, String) -> Unit = { _, _ -> },
    onRemoveFromPlaylist: (String, String) -> Unit = { _, _ -> },
    onDeletePlaylist: (String) -> Unit = {},
    onSetThemeMode: (ThemeMode) -> Unit = {},
    onSyncLinkedFolders: () -> Unit = {},
    onUnlinkFolder: (String) -> Unit = {},
    onLaunchFilePicker: (String) -> Unit = {},
    onLaunchFolderCopyPicker: (String) -> Unit = {},
    onLaunchLinkExternalFolder: () -> Unit = {}
) {
    var currentTabName by rememberSaveable { mutableStateOf(LibraryTab.HOME.name) }
    var subRouteKey by rememberSaveable { mutableStateOf<String?>(null) }
    var importSheetTargetFolder by remember { mutableStateOf<String?>(null) }
    var previewItem by remember { mutableStateOf<MediaItem?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val currentTab = remember(currentTabName) {
        runCatching { LibraryTab.valueOf(currentTabName) }.getOrDefault(LibraryTab.HOME)
    }
    val subRoute = remember(subRouteKey) {
        DashboardSubRoute.decode(subRouteKey)
    }

    fun selectTab(tab: LibraryTab) {
        currentTabName = tab.name
        subRouteKey = null
    }

    fun openSubRoute(route: DashboardSubRoute?) {
        subRouteKey = route?.encode()
    }

    fun handleOpenItem(queue: List<MediaItem>, idx: Int) {
        val tapped = queue.getOrNull(idx) ?: return
        if (tapped.isPlayableMedia) {
            val playableQueue = queue.filter { it.isPlayableMedia }
            val playableIdx = playableQueue.indexOfFirst { it.id == tapped.id }.coerceAtLeast(0)
            onOpenPlayer(playableQueue, playableIdx)
        } else {
            previewItem = tapped
        }
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onClearToast()
    }

    if (!state.ready) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .testTag("library_skeleton_loading"),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(modifier = Modifier.widthIn(max = 840.dp).padding(top = 24.dp)) {
                SkeletonListPlaceholder(count = 6)
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!isInPipMode) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 840.dp

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useRail) {
                            Column {
                                MiniPlayerBar(
                                    playerState = playerState,
                                    onReopen = onReopenPlayerIfActive,
                                    onTogglePlayPause = onTogglePlayPause
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    windowInsets = WindowInsets.navigationBars
                                ) {
                                    LibraryTab.entries.forEach { tab ->
                                        val selected = currentTab == tab && subRoute == null
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { selectTab(tab) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                    contentDescription = tab.label
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = tab.label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                                selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                            ),
                                            modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxHeight()
                            ) {
                                Spacer(modifier = Modifier.weight(0.1f))
                                LibraryTab.entries.forEach { tab ->
                                    val selected = currentTab == tab && subRoute == null
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { selectTab(tab) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = { Text(tab.label, maxLines = 1) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}")
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            VerticalDivider(color = MaterialTheme.colorScheme.outline)
                        }

                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                val navState = subRoute to currentTab
                                Crossfade(
                                    targetState = navState,
                                    animationSpec = tween(durationMillis = 160),
                                    label = "shell_content_transition"
                                ) { (activeSubRoute, activeTab) ->
                                    when (activeSubRoute) {
                                        is DashboardSubRoute.Category -> CategoryFilesScreen(
                                            state = state,
                                            title = activeSubRoute.category.label,
                                            categories = listOf(activeSubRoute.category),
                                            onBack = { openSubRoute(null) },
                                            onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                            onOpenItem = ::handleOpenItem,
                                            onToggleFavorite = onToggleFavorite
                                        )
                                        DashboardSubRoute.ManageStorage -> ManageStorageScreen(
                                            state = state,
                                            onBack = { openSubRoute(null) },
                                            onRunScan = onRunStorageScan,
                                            onOpenRecycleBin = { openSubRoute(DashboardSubRoute.RecycleBin) },
                                            onOpenCategory = { openSubRoute(DashboardSubRoute.Category(it)) }
                                        )
                                        DashboardSubRoute.RecycleBin -> RecycleBinScreen(
                                            state = state,
                                            onBack = { openSubRoute(null) },
                                            onRestore = onRestoreTrash,
                                            onPermanentDelete = onPermanentDelete,
                                            onEmptyTrash = onEmptyTrash
                                        )
                                        DashboardSubRoute.Search -> GlobalSearchScreen(
                                            state = state,
                                            onBack = { openSubRoute(null) },
                                            onOpenItem = ::handleOpenItem,
                                            onToggleFavorite = onToggleFavorite
                                        )
                                        null -> when (activeTab) {
                                            LibraryTab.HOME -> HomeScreen(
                                                state = state,
                                                onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                                onOpenMedia = ::handleOpenItem,
                                                onToggleFavorite = onToggleFavorite,
                                                onOpenCategory = { cat -> openSubRoute(DashboardSubRoute.Category(cat)) },
                                                onOpenSearch = { openSubRoute(DashboardSubRoute.Search) },
                                                onOpenSettings = { selectTab(LibraryTab.SETTINGS) },
                                                onOpenManageStorage = { openSubRoute(DashboardSubRoute.ManageStorage) },
                                                onOpenRecycleBin = { openSubRoute(DashboardSubRoute.RecycleBin) }
                                            )
                                            LibraryTab.MY_FILES -> FileManagerScreen(
                                                state = state,
                                                onImportClick = { folderId -> importSheetTargetFolder = folderId },
                                                onOpenMedia = ::handleOpenItem,
                                                onToggleFavorite = onToggleFavorite,
                                                onCreateFolder = onCreateFolder,
                                                onRenameFolder = onRenameFolder,
                                                onDeleteFolder = onDeleteFolder,
                                                onRenameItem = onRenameItem,
                                                onDuplicateItem = onDuplicateItem,
                                                onMoveItems = onMoveItems,
                                                onDeleteItems = onDeleteItems,
                                                onCreatePlaylist = onCreatePlaylist,
                                                onAddToPlaylist = onAddToPlaylist,
                                                onRemoveFromPlaylist = onRemoveFromPlaylist,
                                                onDeletePlaylist = onDeletePlaylist
                                            )
                                            LibraryTab.MEDIA -> CategoryFilesScreen(
                                                state = state,
                                                title = "Media",
                                                categories = listOf(FileCategory.VIDEOS, FileCategory.AUDIO, FileCategory.IMAGES),
                                                onBack = null,
                                                onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                                onOpenItem = ::handleOpenItem,
                                                onToggleFavorite = onToggleFavorite
                                            )
                                            LibraryTab.DOCUMENTS -> CategoryFilesScreen(
                                                state = state,
                                                title = "Documents & Archives",
                                                categories = listOf(FileCategory.DOCUMENTS, FileCategory.COMPRESSED, FileCategory.OTHER),
                                                onBack = null,
                                                onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                                onOpenItem = ::handleOpenItem,
                                                onToggleFavorite = onToggleFavorite
                                            )
                                            LibraryTab.APPS -> AppsManagerScreen(
                                                state = state,
                                                onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                                onOpenItem = ::handleOpenItem,
                                                onToggleFavorite = onToggleFavorite
                                            )
                                            LibraryTab.SETTINGS -> SettingsScreen(
                                                state = state,
                                                onSetThemeMode = onSetThemeMode,
                                                onSyncLinkedFolders = onSyncLinkedFolders,
                                                onUnlinkFolder = onUnlinkFolder,
                                                onLinkFolderClick = onLaunchLinkExternalFolder
                                            )
                                        }
                                    }
                                }
                            }
                            if (useRail) {
                                MiniPlayerBar(
                                    playerState = playerState,
                                    onReopen = onReopenPlayerIfActive,
                                    onTogglePlayPause = onTogglePlayPause
                                )
                            }
                        }
                    }
                }
            }
        }

        // Fullscreen Player overlay
        if (playerState.isOpen) {
            PlayerScreen(
                state = playerState,
                controller = controller,
                isInPipMode = isInPipMode,
                onClose = { onClosePlayer(playerState.currentItem?.kind == MediaKind.VIDEO) },
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onStepQueue = onStepQueue,
                onJumpToQueueIndex = onJumpToQueueIndex,
                onSetSpeed = onSetSpeed,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onSelectAudioTrack = onSelectAudioTrack,
                onSelectEmbeddedSubtitle = onSelectEmbeddedSubtitle,
                onPickExternalSubtitle = onPickExternalSubtitle,
                onDisableSubtitles = onDisableSubtitles,
                onEnterPip = onEnterPip,
                onRetry = onRetryPlayback
            )
        }

        previewItem?.let { item ->
            FilePreviewDialog(
                item = item,
                onDismiss = { previewItem = null }
            )
        }

        importSheetTargetFolder?.let { targetFolder ->
            ImportBottomSheet(
                onDismiss = { importSheetTargetFolder = null },
                onPickFiles = { onLaunchFilePicker(targetFolder) },
                onImportFolderCopy = { onLaunchFolderCopyPicker(targetFolder) },
                onLinkExternalFolder = onLaunchLinkExternalFolder
            )
        }

        if (importing) {
            ImportingProgressDialog()
        }
    }
}

@Composable
private fun MiniPlayerBar(
    playerState: PlayerUiState,
    onReopen: () -> Unit,
    onTogglePlayPause: () -> Unit
) {
    val active = playerState.currentItem
    if (playerState.isOpen || active == null) return

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onReopen)
            .testTag("mini_player_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = active.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (playerState.isPlaying) "Playing · Tap to open" else "Paused · Tap to resume",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onTogglePlayPause) {
                Icon(
                    imageVector = if (playerState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
