package com.example.ui

import android.content.Intent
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
import androidx.compose.material3.CircularProgressIndicator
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
import com.example.model.FileCategory
import com.example.model.MediaKind
import com.example.model.ROOT_FOLDER_ID
import com.example.ui.components.ApkInspectorDialog
import com.example.ui.components.ExternalViewerFallbackDialog
import com.example.ui.components.ImportBottomSheet
import com.example.ui.components.ImportingProgressDialog
import com.example.ui.screens.ArchiveManagerScreen
import com.example.ui.screens.DuplicatesScreen
import com.example.ui.screens.FileManagerScreen
import com.example.ui.screens.FileSubScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImageViewerScreen
import com.example.ui.screens.InstalledAppsScreen
import com.example.ui.screens.LargeFilesScreen
import com.example.ui.screens.MediaCategoryScreen
import com.example.ui.screens.OldMediaScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.RecycleBinScreen
import com.example.ui.screens.SafBrowserScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StorageDashboardScreen
import com.example.ui.screens.TextViewerScreen
import androidx.compose.foundation.shape.RoundedCornerShape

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
    onLaunchPhotoPicker: (String) -> Unit,
    onLaunchFilePicker: (String) -> Unit,
    onLaunchFolderCopyPicker: (String) -> Unit,
    onLaunchLinkExternalFolder: () -> Unit,
    onLaunchSubtitlePicker: () -> Unit,
    onEnterPip: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.libraryState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val controller by viewModel.controllerFlow.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()

    val storageOverview by viewModel.fileTools.storageOverview.collectAsStateWithLifecycle()
    val largeFilesState by viewModel.fileTools.largeFiles.collectAsStateWithLifecycle()
    val duplicatesState by viewModel.fileTools.duplicates.collectAsStateWithLifecycle()
    val oldMediaState by viewModel.fileTools.oldMedia.collectAsStateWithLifecycle()
    val archiveState by viewModel.fileTools.archive.collectAsStateWithLifecycle()
    val installedAppsState by viewModel.fileTools.installedApps.collectAsStateWithLifecycle()
    val safBrowserState by viewModel.fileTools.safBrowser.collectAsStateWithLifecycle()
    val activeViewer by viewModel.fileTools.activeViewer.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(LibraryTab.HOME) }
    var fileSubScreen by remember { mutableStateOf(FileSubScreen.MAIN) }
    var pendingFileCategory by remember { mutableStateOf<FileCategory?>(null) }
    var importSheetTargetFolder by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    if (!state.ready) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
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
                                            onClick = {
                                                currentTab = tab
                                                if (tab != LibraryTab.FILES) fileSubScreen = FileSubScreen.MAIN
                                            },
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
                                        onClick = {
                                            currentTab = tab
                                            if (tab != LibraryTab.FILES) fileSubScreen = FileSubScreen.MAIN
                                        },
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
                                when (currentTab) {
                                    LibraryTab.HOME -> HomeScreen(
                                        state = state,
                                        onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                        onOpenMedia = { q, idx -> viewModel.openPlayer(q, idx) },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) }
                                    )
                                    LibraryTab.VIDEOS -> MediaCategoryScreen(
                                        state = state,
                                        kind = MediaKind.VIDEO,
                                        onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                        onOpenMedia = { q, idx -> viewModel.openPlayer(q, idx) },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) }
                                    )
                                    LibraryTab.MUSIC -> MediaCategoryScreen(
                                        state = state,
                                        kind = MediaKind.AUDIO,
                                        onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                        onOpenMedia = { q, idx -> viewModel.openPlayer(q, idx) },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) }
                                    )
                                    LibraryTab.FILES -> FileManagerScreen(
                                        state = state,
                                        subScreen = fileSubScreen,
                                        onChangeSubScreen = { fileSubScreen = it },
                                        requestedCategoryFilter = pendingFileCategory,
                                        onClearRequestedCategory = { pendingFileCategory = null },
                                        storageOverview = storageOverview,
                                        loadThumbnail = { entry -> viewModel.fileTools.loadThumbnail(entry) },
                                        onRefreshStorage = { viewModel.fileTools.refreshStorageOverview() },
                                        onImportClick = { folderId -> importSheetTargetFolder = folderId },
                                        onLinkExternalFolder = onLaunchLinkExternalFolder,
                                        onOpenSafFolder = { uri, label -> viewModel.fileTools.openSafFolder(uri, label) },
                                        onOpenFile = { entry, list -> viewModel.openFileEntry(entry, list) },
                                        onOpenMediaQueue = { q, idx -> viewModel.openPlayer(q, idx) },
                                        onShareFiles = { entries ->
                                            val shareIntent = viewModel.fileTools.buildShareIntent(entries)
                                            if (shareIntent != null) {
                                                try {
                                                    context.startActivity(Intent.createChooser(shareIntent, "Share files"))
                                                } catch (_: Exception) {
                                                    viewModel.showToast("No app available to share these files.")
                                                }
                                            } else {
                                                viewModel.showToast("Selected files cannot be shared.")
                                            }
                                        },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                                        onCreateFolder = { name, parentId -> viewModel.createFolder(name, parentId) },
                                        onCreateTextFile = { name, content, folderId -> viewModel.createTextFile(name, content, folderId) },
                                        onRenameFolder = { id, name -> viewModel.renameFolder(id, name) },
                                        onDeleteFolder = { id -> viewModel.deleteFolder(id) },
                                        onRenameItem = { id, name -> viewModel.renameItem(id, name) },
                                        onDuplicateItem = { id -> viewModel.duplicateItem(id) },
                                        onCopyItems = { ids, folderId -> viewModel.copyItems(ids, folderId) },
                                        onMoveItems = { ids, folderId -> viewModel.moveItems(ids, folderId) },
                                        onDeleteItems = { ids -> viewModel.deleteItems(ids) },
                                        onCompressToZip = { ids, zipName, folderId ->
                                            viewModel.fileTools.createZipInLibrary(ids, zipName, folderId)
                                        },
                                        onComputeSha256 = { id -> viewModel.repository.computeSha256ForEntry(id) },
                                        onCreatePlaylist = { name, ids -> viewModel.createPlaylist(name, ids) },
                                        onAddToPlaylist = { plId, itemId -> viewModel.addToPlaylist(plId, itemId) },
                                        onRemoveFromPlaylist = { plId, itemId -> viewModel.removeFromPlaylist(plId, itemId) },
                                        onDeletePlaylist = { plId -> viewModel.deletePlaylist(plId) },
                                        subScreenContent = { activeSub ->
                                            when (activeSub) {
                                                FileSubScreen.STORAGE_DASHBOARD -> StorageDashboardScreen(
                                                    overview = storageOverview,
                                                    recycleBinCount = state.recycleBin.size,
                                                    onRefresh = { viewModel.fileTools.refreshStorageOverview() },
                                                    onOpenLargeFiles = { fileSubScreen = FileSubScreen.LARGE_FILES },
                                                    onOpenDuplicates = { fileSubScreen = FileSubScreen.DUPLICATES },
                                                    onOpenOldMedia = { fileSubScreen = FileSubScreen.OLD_MEDIA },
                                                    onOpenRecycleBin = { fileSubScreen = FileSubScreen.RECYCLE_BIN },
                                                    onOpenInstalledApps = { fileSubScreen = FileSubScreen.INSTALLED_APPS },
                                                    onOpenCategory = { cat ->
                                                        pendingFileCategory = cat
                                                        fileSubScreen = FileSubScreen.MAIN
                                                    },
                                                    onBack = { fileSubScreen = FileSubScreen.MAIN }
                                                )
                                                FileSubScreen.LARGE_FILES -> LargeFilesScreen(
                                                    state = largeFilesState,
                                                    libraryState = state,
                                                    loadThumbnail = { cand -> viewModel.fileTools.loadCandidateThumbnail(cand) },
                                                    onScan = { minBytes, cat -> viewModel.fileTools.scanLargeFiles(minBytes, cat) },
                                                    onOpenCandidate = { entry -> viewModel.openFileEntry(entry) },
                                                    onMoveSelected = { ids, folderId -> viewModel.moveItems(ids, folderId) },
                                                    onDeleteSelected = { ids -> viewModel.deleteItems(ids) },
                                                    onBack = { fileSubScreen = FileSubScreen.MAIN }
                                                )
                                                FileSubScreen.DUPLICATES -> DuplicatesScreen(
                                                    state = duplicatesState,
                                                    libraryState = state,
                                                    history = state.duplicateHistory,
                                                    loadThumbnail = { cand -> viewModel.fileTools.loadCandidateThumbnail(cand) },
                                                    onStartScan = { viewModel.fileTools.startDuplicateScan() },
                                                    onCancelScan = { viewModel.fileTools.cancelDuplicateScan() },
                                                    onOpenCandidate = { entry -> viewModel.openFileEntry(entry) },
                                                    onDeleteSelectedCopies = { ids -> viewModel.deleteItems(ids) },
                                                    onBack = { fileSubScreen = FileSubScreen.MAIN }
                                                )
                                                FileSubScreen.OLD_MEDIA -> OldMediaScreen(
                                                    state = oldMediaState,
                                                    libraryState = state,
                                                    loadThumbnail = { cand -> viewModel.fileTools.loadCandidateThumbnail(cand) },
                                                    onScan = { days -> viewModel.fileTools.scanOldMedia(days) },
                                                    onOpenCandidate = { entry -> viewModel.openFileEntry(entry) },
                                                    onMoveSelected = { ids, folderId -> viewModel.moveItems(ids, folderId) },
                                                    onDeleteSelected = { ids -> viewModel.deleteItems(ids) },
                                                    onBack = { fileSubScreen = FileSubScreen.MAIN }
                                                )
                                                FileSubScreen.RECYCLE_BIN -> RecycleBinScreen(
                                                    entries = state.recycleBin,
                                                    onRestore = { ids -> viewModel.restoreFromRecycleBin(ids) },
                                                    onDeletePermanently = { ids -> viewModel.permanentlyDeleteFromRecycleBin(ids) },
                                                    onEmptyBin = { viewModel.emptyRecycleBin() },
                                                    onBack = { fileSubScreen = FileSubScreen.MAIN }
                                                )
                                                FileSubScreen.INSTALLED_APPS -> InstalledAppsScreen(
                                                    state = installedAppsState,
                                                    installedAppsRepo = viewModel.repository.installedAppsRepo,
                                                    onRefresh = { viewModel.fileTools.loadInstalledApps() },
                                                    onToast = { viewModel.showToast(it) },
                                                    onBack = { fileSubScreen = FileSubScreen.MAIN }
                                                )
                                                FileSubScreen.SAF_BROWSER -> SafBrowserScreen(
                                                    state = safBrowserState,
                                                    onNavigateInto = { node -> viewModel.fileTools.navigateSafInto(node) },
                                                    onNavigateBreadcrumb = { idx -> viewModel.fileTools.navigateSafToBreadcrumb(idx) },
                                                    onRefresh = { viewModel.fileTools.refreshCurrentSafDirectory() },
                                                    onCreateSubfolder = { name -> viewModel.fileTools.createSafSubfolder(name) },
                                                    onRenameNode = { node, name -> viewModel.fileTools.renameSafNode(node, name) },
                                                    onDeleteNode = { node -> viewModel.fileTools.deleteSafNode(node) },
                                                    onImportToLibrary = { uri -> viewModel.importFiles(listOf(uri), ROOT_FOLDER_ID) },
                                                    onClose = {
                                                        viewModel.fileTools.closeSafBrowser()
                                                        fileSubScreen = FileSubScreen.MAIN
                                                    }
                                                )
                                                FileSubScreen.MAIN -> {}
                                            }
                                        }
                                    )
                                    LibraryTab.SETTINGS -> SettingsScreen(
                                        state = state,
                                        onSetThemeMode = { viewModel.setThemeMode(it) },
                                        onSyncLinkedFolders = { viewModel.syncLinkedFolders() },
                                        onUnlinkFolder = { viewModel.unlinkExternalFolder(it) },
                                        onLinkFolderClick = onLaunchLinkExternalFolder
                                    )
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

        // Fullscreen Media3 Player overlay
        if (playerState.isOpen) {
            PlayerScreen(
                state = playerState,
                controller = controller,
                isInPipMode = isInPipMode,
                onClose = { viewModel.closePlayer(stopPlayback = playerState.currentItem?.kind == MediaKind.VIDEO) },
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
                onRetry = { viewModel.retryCurrentPlayback() }
            )
        }

        // Document / Image / Archive / APK Viewers
        when (val viewer = activeViewer) {
            is ActiveFileViewer.Pdf -> {
                PdfViewerScreen(
                    entry = viewer.entry,
                    uri = viewer.uri,
                    onSaveReadingState = { pg, marks ->
                        viewModel.updatePdfReadingState(viewer.entry.id, pg, marks)
                    },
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
                    onExtractToFolder = { destFolderId, strategy ->
                        viewModel.fileTools.extractArchiveToLibrary(viewer.uri, destFolderId, strategy)
                    },
                    onCancelOperation = { viewModel.fileTools.cancelArchiveJob() },
                    onClose = { viewModel.fileTools.closeViewer() }
                )
            }
            is ActiveFileViewer.Apk -> {
                val externalIntent = viewModel.fileTools.buildExternalOpenIntent(viewer.entry)
                ApkInspectorDialog(
                    entry = viewer.entry,
                    info = viewer.info,
                    onOpenExternal = {
                        viewModel.fileTools.closeViewer()
                        if (externalIntent != null) {
                            try {
                                context.startActivity(externalIntent)
                            } catch (_: Exception) {
                                viewModel.showToast("Cannot launch external installer/viewer.")
                            }
                        } else {
                            viewModel.showToast("No external handler available for this APK.")
                        }
                    },
                    onDismiss = { viewModel.fileTools.closeViewer() }
                )
            }
            is ActiveFileViewer.ExternalFallback -> {
                val externalIntent = viewModel.fileTools.buildExternalOpenIntent(viewer.entry)
                ExternalViewerFallbackDialog(
                    entry = viewer.entry,
                    canOpenExternal = externalIntent != null,
                    onOpenExternal = {
                        viewModel.fileTools.closeViewer()
                        if (externalIntent != null) {
                            try {
                                context.startActivity(externalIntent)
                            } catch (_: Exception) {
                                viewModel.showToast("No compatible viewer app found.")
                            }
                        }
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
