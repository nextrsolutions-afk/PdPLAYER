package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.ROOT_FOLDER_ID
import com.example.ui.components.ApkInspectorDialog
import com.example.ui.components.ExternalViewerFallbackDialog
import com.example.ui.components.ImportBottomSheet
import com.example.ui.components.ImportingProgressDialog
import com.example.ui.components.LibraryLoadingSkeleton
import com.example.ui.components.rememberReducedMotion
import com.example.ui.screens.ArchiveManagerScreen
import com.example.ui.screens.FileManagerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImageViewerScreen
import com.example.ui.screens.MediaCategoryScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TextViewerScreen

enum class LibraryTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("Home", Icons.Filled.Home, Icons.Outlined.Home),
    VIDEOS("Videos", Icons.Filled.Movie, Icons.Outlined.Movie),
    MUSIC("Music", Icons.Filled.MusicNote, Icons.Outlined.MusicNote),
    FILES("Files", Icons.Filled.FolderOpen, Icons.Outlined.FolderOpen),
    SETTINGS("Settings", Icons.Filled.Tune, Icons.Outlined.Tune)
}

@Composable
fun LibraryShell(
    viewModel: LibraryViewModel,
    isInPipMode: Boolean,
    onLaunchFilePicker: (String) -> Unit,
    onLaunchPhotoPicker: (String) -> Unit = {},
    onLaunchFolderCopyPicker: (String) -> Unit,
    onLaunchLinkExternalFolder: () -> Unit,
    onLaunchSubtitlePicker: () -> Unit,
    onEnterPip: () -> Unit,
    onEnsureNotificationPermissionIfNeeded: (MediaKind) -> Unit = {}
) {
    val context = LocalContext.current
    val state by viewModel.libraryState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val controller by viewModel.controllerFlow.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val activeViewer by viewModel.fileTools.activeViewer.collectAsStateWithLifecycle()
    val archiveState by viewModel.fileTools.archive.collectAsStateWithLifecycle()
    val reducedMotion = rememberReducedMotion()

    var currentTab by remember { mutableStateOf(LibraryTab.HOME) }
    var importSheetTargetFolder by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val openMediaWithPermissions: (List<MediaItem>, Int) -> Unit = { queue, idx ->
        queue.getOrNull(idx)?.let { target ->
            if (target.kind == MediaKind.AUDIO && state.preferences.backgroundAudioEnabled) {
                onEnsureNotificationPermissionIfNeeded(target.kind)
            }
        }
        viewModel.openPlayer(queue, idx)
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    if (!state.ready) {
        LibraryLoadingSkeleton(reducedMotion = reducedMotion)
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
                                    onReopen = { viewModel.reopenPlayerIfActive() },
                                    onTogglePlayPause = { viewModel.togglePlayPause() }
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    windowInsets = WindowInsets.navigationBars
                                ) {
                                    LibraryTab.entries.forEach { tab ->
                                        val selected = currentTab == tab
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { currentTab = tab },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                    contentDescription = tab.label
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = tab.label,
                                                    maxLines = 1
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
                                    val selected = currentTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = { Text(tab.label) },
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
                                AnimatedContent(
                                    targetState = currentTab,
                                    transitionSpec = {
                                        val dur = if (reducedMotion) 0 else 180
                                        fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                                    },
                                    label = "tab_content"
                                ) { tab ->
                                    when (tab) {
                                        LibraryTab.HOME -> HomeScreen(
                                            state = state,
                                            onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                            onOpenMedia = openMediaWithPermissions,
                                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                                            thumbnailLoader = viewModel::loadThumbnail
                                        )
                                        LibraryTab.VIDEOS -> MediaCategoryScreen(
                                            state = state,
                                            kind = MediaKind.VIDEO,
                                            onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                            onOpenMedia = openMediaWithPermissions,
                                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                                            thumbnailLoader = viewModel::loadThumbnail
                                        )
                                        LibraryTab.MUSIC -> MediaCategoryScreen(
                                            state = state,
                                            kind = MediaKind.AUDIO,
                                            onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                            onOpenMedia = openMediaWithPermissions,
                                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                                            thumbnailLoader = viewModel::loadThumbnail
                                        )
                                        LibraryTab.FILES -> FileManagerScreen(
                                            state = state,
                                            onImportClick = { folderId -> importSheetTargetFolder = folderId },
                                            onOpenMedia = openMediaWithPermissions,
                                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                                            onCreateFolder = { name, parentId -> viewModel.createFolder(name, parentId) },
                                            onRenameFolder = { id, name -> viewModel.renameFolder(id, name) },
                                            onDeleteFolder = { id -> viewModel.deleteFolder(id) },
                                            onRenameItem = { id, name -> viewModel.renameItem(id, name) },
                                            onDuplicateItem = { id -> viewModel.duplicateItem(id) },
                                            onMoveItems = { ids, folderId -> viewModel.moveItems(ids, folderId) },
                                            onDeleteItems = { ids -> viewModel.deleteItems(ids) },
                                            onCreatePlaylist = { name, ids -> viewModel.createPlaylist(name, ids) },
                                            onAddToPlaylist = { plId, itemId -> viewModel.addToPlaylist(plId, itemId) },
                                            onRemoveFromPlaylist = { plId, itemId -> viewModel.removeFromPlaylist(plId, itemId) },
                                            onDeletePlaylist = { plId -> viewModel.deletePlaylist(plId) },
                                            thumbnailLoader = viewModel::loadThumbnail,
                                            fileTools = viewModel.fileTools,
                                            installedAppsRepo = viewModel.installedAppsRepo,
                                            onOpenFileEntry = { entry, listContext ->
                                                if (entry.mediaKindOrNull == MediaKind.AUDIO && state.preferences.backgroundAudioEnabled) {
                                                    onEnsureNotificationPermissionIfNeeded(MediaKind.AUDIO)
                                                }
                                                viewModel.openFileEntry(entry, listContext)
                                            },
                                            onCopyItems = { ids, fid -> viewModel.copyItems(ids, fid) },
                                            onCreateTextFile = { name, content, fid -> viewModel.createTextFile(name, content, fid) },
                                            onRestoreFromRecycleBin = { ids -> viewModel.restoreFromRecycleBin(ids) },
                                            onPermanentDeleteRecycleBin = { ids -> viewModel.permanentlyDeleteFromRecycleBin(ids) },
                                            onEmptyRecycleBin = { viewModel.emptyRecycleBin() },
                                            onLinkExternalFolder = onLaunchLinkExternalFolder,
                                            onImportSafFile = { uri, fid -> viewModel.importFiles(listOf(uri), fid) },
                                            onComputeSha256 = { entry -> viewModel.computeEntrySha256(entry) },
                                            onToast = { viewModel.showToast(it) },
                                            loadFileThumbnail = viewModel::loadFileThumbnail
                                        )
                                        LibraryTab.SETTINGS -> SettingsScreen(
                                            state = state,
                                            onSetThemeMode = { viewModel.setThemeMode(it) },
                                            onUpdatePreferences = { viewModel.updatePreferences(it) },
                                            onClearCache = { viewModel.clearCache() },
                                            onClearPlaybackHistory = { viewModel.clearPlaybackHistory() },
                                            onSyncLinkedFolders = { viewModel.syncLinkedFolders() },
                                            onUnlinkFolder = { viewModel.unlinkExternalFolder(it) },
                                            onLinkFolderClick = onLaunchLinkExternalFolder
                                        )
                                    }
                                }
                            }
                            if (useRail) {
                                MiniPlayerBar(
                                    playerState = playerState,
                                    onReopen = { viewModel.reopenPlayerIfActive() },
                                    onTogglePlayPause = { viewModel.togglePlayPause() }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Fullscreen Player overlay with reduced-motion aware transition
        AnimatedVisibility(
            visible = playerState.isOpen,
            enter = if (reducedMotion) fadeIn(tween(0)) else slideInVertically(tween(220)) { it / 4 } + fadeIn(tween(200)),
            exit = if (reducedMotion) fadeOut(tween(0)) else slideOutVertically(tween(200)) { it / 4 } + fadeOut(tween(180))
        ) {
            PlayerScreen(
                state = playerState,
                preferences = state.preferences,
                controller = controller,
                isInPipMode = isInPipMode,
                thumbnailLoader = viewModel::loadThumbnail,
                onClose = { viewModel.closePlayer(stopPlayback = playerState.currentItem?.kind == MediaKind.VIDEO) },
                onTogglePlayPause = { viewModel.togglePlayPause() },
                onSeekTo = { viewModel.seekTo(it) },
                onStepQueue = { viewModel.stepQueue(it) },
                onJumpToQueueIndex = { viewModel.jumpToQueueIndex(it) },
                onSetSpeed = { viewModel.setPlaybackSpeed(it) },
                onSetAspectRatio = { viewModel.setAspectRatioMode(it) },
                onToggleShuffle = { viewModel.toggleShuffle() },
                onCycleRepeat = { viewModel.cycleRepeatMode() },
                onSelectAudioTrack = { viewModel.selectAudioTrack(it) },
                onSelectEmbeddedSubtitle = { viewModel.selectEmbeddedSubtitleTrack(it) },
                onPickExternalSubtitle = onLaunchSubtitlePicker,
                onDisableSubtitles = { viewModel.disableSubtitles() },
                onAdjustSubtitleSync = { viewModel.adjustSubtitleSync(it) },
                onResetSubtitleSync = { viewModel.resetSubtitleSync() },
                onUpdatePreferences = { viewModel.updatePreferences(it) },
                onEnterPip = onEnterPip,
                onRetry = { viewModel.retryCurrentPlayback() },
                onSkipAfterError = { viewModel.skipAfterError() }
            )
        }

        when (val viewer = activeViewer) {
            is ActiveFileViewer.Pdf -> {
                PdfViewerScreen(
                    entry = viewer.entry,
                    uri = viewer.uri,
                    onSaveReadingState = { pg, bms -> viewModel.savePdfReadingState(viewer.entry.id, pg, bms) },
                    onClose = { viewModel.fileTools.closeViewer() }
                )
            }
            is ActiveFileViewer.Text -> {
                TextViewerScreen(
                    entry = viewer.entry,
                    uri = viewer.uri,
                    isRtf = viewer.isRtf,
                    onToast = { viewModel.showToast(it) },
                    onClose = { viewModel.fileTools.closeViewer() }
                )
            }
            is ActiveFileViewer.Image -> {
                ImageViewerScreen(
                    entry = viewer.entry,
                    uri = viewer.uri,
                    onClose = { viewModel.fileTools.closeViewer() }
                )
            }
            is ActiveFileViewer.Archive -> {
                ArchiveManagerScreen(
                    title = viewer.title,
                    archiveUri = viewer.uri,
                    state = archiveState,
                    libraryState = state,
                    onPreviewEntry = { entryPath -> viewModel.fileTools.previewZipEntry(viewer.uri, entryPath) },
                    onDismissPreview = { viewModel.fileTools.dismissZipPreview() },
                    onExtractToFolder = { destId, strategy ->
                        viewModel.fileTools.extractArchiveToLibrary(viewer.uri, destId, strategy)
                    },
                    onCancelOperation = { viewModel.fileTools.cancelArchiveJob() },
                    onClose = { viewModel.fileTools.closeViewer() }
                )
            }
            is ActiveFileViewer.Apk -> {
                ApkInspectorDialog(
                    entry = viewer.entry,
                    info = viewer.info,
                    onOpenExternal = {
                        val intent = viewModel.fileTools.buildExternalOpenIntent(viewer.entry)
                        if (intent != null) {
                            try {
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                viewModel.showToast("Could not open APK externally.")
                            }
                        } else {
                            viewModel.showToast("No compatible app found on this device.")
                        }
                        viewModel.fileTools.closeViewer()
                    },
                    onDismiss = { viewModel.fileTools.closeViewer() }
                )
            }
            is ActiveFileViewer.ExternalFallback -> {
                val externalIntent = remember(viewer.entry.id) {
                    viewModel.fileTools.buildExternalOpenIntent(viewer.entry)
                }
                ExternalViewerFallbackDialog(
                    entry = viewer.entry,
                    canOpenExternal = externalIntent != null,
                    onOpenExternal = {
                        if (externalIntent != null) {
                            try {
                                context.startActivity(externalIntent)
                            } catch (_: Exception) {
                                viewModel.showToast("No compatible viewer app available.")
                            }
                        }
                        viewModel.fileTools.closeViewer()
                    },
                    onDismiss = { viewModel.fileTools.closeViewer() }
                )
            }
            null -> {}
        }

        importSheetTargetFolder?.let { targetFolder ->
            ImportBottomSheet(
                onDismiss = { importSheetTargetFolder = null },
                onPickPhotosAndVideos = { onLaunchPhotoPicker(targetFolder) },
                onPickFiles = { onLaunchFilePicker(targetFolder) },
                onImportFolderCopy = { onLaunchFolderCopyPicker(targetFolder) },
                onLinkExternalFolder = onLaunchLinkExternalFolder
            )
        }

        if (importing) {
            ImportingProgressDialog(onCancel = { viewModel.cancelImport() })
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

    val progress = if (playerState.durationMs > 0L) {
        (playerState.positionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(200),
        label = "mini_player_progress"
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onReopen)
            .testTag("mini_player_bar")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { animatedProgress },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
            )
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
                        text = active.displayTitle,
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
}
