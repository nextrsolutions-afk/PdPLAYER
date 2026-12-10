package com.example.ui

import android.content.Intent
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
import androidx.compose.foundation.layout.safeDrawingPadding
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.DiscoveredFilterCategory
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.model.MediaKind
import com.example.model.ROOT_FOLDER_ID
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.ApkInspectorDialog
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.DetailsBottomSheet
import com.example.ui.components.ExternalViewerFallbackDialog
import com.example.ui.components.ImportBottomSheet
import com.example.ui.components.ImportingProgressDialog
import com.example.ui.components.LibraryLoadingSkeleton
import com.example.ui.components.MediaTileAction
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.components.TextPromptDialog
import com.example.ui.components.rememberReducedMotion
import com.example.ui.screens.ArchiveManagerScreen
import com.example.ui.screens.DeviceBrowserScreen
import com.example.ui.screens.DuplicatesScreen
import com.example.ui.screens.FileManagerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImageViewerScreen
import com.example.ui.screens.InstalledAppsScreen
import com.example.ui.screens.LargeFilesScreen
import com.example.ui.screens.MediaCategoryScreen
import com.example.ui.screens.OldMediaScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.PrivateFolderScreen
import com.example.ui.screens.RecycleBinScreen
import com.example.ui.screens.SafBrowserScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StorageDashboardScreen
import com.example.ui.screens.TextViewerScreen
import java.io.File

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

private enum class FileToolRoute {
    STORAGE_DASHBOARD,
    LARGE_FILES,
    DUPLICATES,
    OLD_MEDIA,
    RECYCLE_BIN,
    INSTALLED_APPS,
    PRIVATE_FOLDER
}

@UnstableApi
@Composable
fun LibraryShell(
    viewModel: LibraryViewModel,
    isInPipMode: Boolean,
    onLaunchPhotoPicker: (String) -> Unit = {},
    onLaunchFolderCopyPicker: (String) -> Unit,
    onLaunchLinkExternalFolder: () -> Unit,
    onLaunchSubtitlePicker: () -> Unit,
    onEnterPip: () -> Unit,
    onEnsureNotificationPermissionIfNeeded: (MediaKind) -> Unit = {},
    onRequestStoragePermission: () -> Unit = {}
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
    val deviceBrowserState by viewModel.fileTools.deviceBrowser.collectAsStateWithLifecycle()
    val activeViewer by viewModel.fileTools.activeViewer.collectAsStateWithLifecycle()

    val reducedMotion = rememberReducedMotion()
    val shellScope = rememberCoroutineScope()

    var currentTabName by rememberSaveable { mutableStateOf(LibraryTab.HOME.name) }
    val currentTab = remember(currentTabName) {
        LibraryTab.entries.find { it.name == currentTabName } ?: LibraryTab.HOME
    }
    var importSheetTargetFolder by remember { mutableStateOf<String?>(null) }
    var activeToolRoute by remember { mutableStateOf<FileToolRoute?>(null) }
    var requestedCategoryFilter by remember { mutableStateOf<FileCategory?>(null) }
    var requestedDiscoveredFilter by remember { mutableStateOf<DiscoveredFilterCategory?>(null) }
    var shellPlaylistTargetId by remember { mutableStateOf<String?>(null) }
    var showNewShellPlaylistDialog by remember { mutableStateOf(false) }
    var categoryDetailsItem by remember { mutableStateOf<MediaItem?>(null) }
    var categoryRenameItem by remember { mutableStateOf<MediaItem?>(null) }
    var categoryMoveItem by remember { mutableStateOf<MediaItem?>(null) }
    var categoryDeleteItem by remember { mutableStateOf<MediaItem?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val openMediaWithPermissions: (List<MediaItem>, Int) -> Unit = { queue, idx ->
        queue.getOrNull(idx)?.let { target ->
            if (target.kind == MediaKind.AUDIO && state.preferences.backgroundAudioEnabled) {
                onEnsureNotificationPermissionIfNeeded(target.kind)
            }
        }
        viewModel.openPlayer(queue, idx)
    }

    val openEntryWithPermissions: (FileEntry) -> Unit = { entry ->
        val detectedCategory = FileTypeRegistry.classify(entry.name, entry.mimeType).category
        val isAudio = entry.category == FileCategory.AUDIO || detectedCategory == FileCategory.AUDIO
        if (isAudio && state.preferences.backgroundAudioEnabled) {
            onEnsureNotificationPermissionIfNeeded(MediaKind.AUDIO)
        }
        viewModel.openFileEntry(entry)
    }

    fun shareEntries(entries: List<FileEntry>) {
        shellScope.launch {
            val shareIntent = withContext(Dispatchers.IO) {
                viewModel.fileTools.buildShareIntent(entries)
            }
            if (shareIntent == null) {
                viewModel.showToast("Selected files cannot be shared.")
                return@launch
            }
            try {
                context.startActivity(Intent.createChooser(shareIntent, "Share"))
            } catch (_: Exception) {
                viewModel.showToast("No app found to handle sharing.")
            }
        }
    }

    fun openExternal(entry: FileEntry) {
        shellScope.launch {
            val intent = withContext(Dispatchers.IO) {
                viewModel.fileTools.buildExternalOpenIntent(entry)
            }
            if (intent == null) {
                viewModel.showToast("No compatible app found for ${entry.name}.")
                return@launch
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                viewModel.showToast("Could not open ${entry.name} externally.")
            }
        }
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

    val hasFullscreenOverlay = activeToolRoute != null ||
        safBrowserState.treeUri != null ||
        deviceBrowserState.isOpen ||
        activeViewer != null ||
        playerState.isOpen

    Box(modifier = Modifier.fillMaxSize()) {
        if (!isInPipMode) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 840.dp

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = {
                        if (!hasFullscreenOverlay) {
                            SnackbarHost(snackbarHostState)
                        }
                    },
                    topBar = {
                        if (!hasFullscreenOverlay) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { currentTabName = LibraryTab.SETTINGS.name },
                                    modifier = Modifier.testTag("open_settings_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Tune,
                                        contentDescription = "Settings",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    },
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
                                    LibraryTab.entries.filter { it != LibraryTab.SETTINGS }.forEach { tab ->
                                        val selected = currentTab == tab
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { currentTabName = tab.name },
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
                                LibraryTab.entries.filter { it != LibraryTab.SETTINGS }.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { currentTabName = tab.name },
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
                                            thumbnailLoader = viewModel::loadThumbnail,
                                            onRequestStoragePermission = onRequestStoragePermission,
                                            onDismissStorageBanner = { viewModel.dismissStoragePromptBanner() }
                                        )
                                        LibraryTab.VIDEOS -> MediaCategoryScreen(
                                            state = state,
                                            kind = MediaKind.VIDEO,
                                            onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                            onOpenMedia = openMediaWithPermissions,
                                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                                            thumbnailLoader = viewModel::loadThumbnail,
                                            onMenuAction = { item, action ->
                                                when (action) {
                                                    MediaTileAction.DETAILS -> categoryDetailsItem = item
                                                    MediaTileAction.SHARE -> {
                                                        state.allAccessibleFiles.find { it.id == item.id }
                                                            ?.let { shareEntries(listOf(it)) }
                                                            ?: viewModel.showToast("This file cannot be shared.")
                                                    }
                                                    MediaTileAction.RENAME -> categoryRenameItem = item
                                                    MediaTileAction.DUPLICATE -> viewModel.duplicateItem(item.id)
                                                    MediaTileAction.MOVE -> categoryMoveItem = item
                                                    MediaTileAction.ADD_TO_PLAYLIST -> shellPlaylistTargetId = item.id
                                                    MediaTileAction.DELETE -> {
                                                        if (!state.preferences.confirmBeforeDelete) {
                                                            viewModel.deleteItems(setOf(item.id))
                                                        } else {
                                                            categoryDeleteItem = item
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                        LibraryTab.MUSIC -> MediaCategoryScreen(
                                            state = state,
                                            kind = MediaKind.AUDIO,
                                            onImportClick = { importSheetTargetFolder = ROOT_FOLDER_ID },
                                            onOpenMedia = openMediaWithPermissions,
                                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                                            thumbnailLoader = viewModel::loadThumbnail,
                                            onMenuAction = { item, action ->
                                                when (action) {
                                                    MediaTileAction.DETAILS -> categoryDetailsItem = item
                                                    MediaTileAction.SHARE -> {
                                                        state.allAccessibleFiles.find { it.id == item.id }
                                                            ?.let { shareEntries(listOf(it)) }
                                                            ?: viewModel.showToast("This file cannot be shared.")
                                                    }
                                                    MediaTileAction.RENAME -> categoryRenameItem = item
                                                    MediaTileAction.DUPLICATE -> viewModel.duplicateItem(item.id)
                                                    MediaTileAction.MOVE -> categoryMoveItem = item
                                                    MediaTileAction.ADD_TO_PLAYLIST -> shellPlaylistTargetId = item.id
                                                    MediaTileAction.DELETE -> {
                                                        if (!state.preferences.confirmBeforeDelete) {
                                                            viewModel.deleteItems(setOf(item.id))
                                                        } else {
                                                            categoryDeleteItem = item
                                                        }
                                                    }
                                                }
                                            }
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
                                            storageOverview = storageOverview,
                                            loadEntryThumbnail = viewModel.fileTools::loadThumbnail,
                                            requestedCategoryFilter = requestedCategoryFilter,
                                            onClearRequestedCategory = { requestedCategoryFilter = null },
                                            onOpenFile = openEntryWithPermissions,
                                            onCopyItems = { ids, folderId -> viewModel.copyItems(ids, folderId) },
                                            onCreateTextFile = { fileName, content, folderId ->
                                                viewModel.createTextFile(fileName, content, folderId)
                                            },
                                            onShareFiles = ::shareEntries,
                                            onCompressZip = { ids, zipName, folderId ->
                                                viewModel.fileTools.createZipInLibrary(ids, zipName, folderId)
                                            },
                                            onComputeSha256 = { entry -> viewModel.computeFileSha256(entry.id) },
                                            onOpenStorageDashboard = {
                                                viewModel.fileTools.refreshStorageOverview()
                                                activeToolRoute = FileToolRoute.STORAGE_DASHBOARD
                                            },
                                            onOpenLargeFiles = { activeToolRoute = FileToolRoute.LARGE_FILES },
                                            onOpenDuplicates = { activeToolRoute = FileToolRoute.DUPLICATES },
                                            onOpenOldMedia = { activeToolRoute = FileToolRoute.OLD_MEDIA },
                                            onOpenRecycleBin = { activeToolRoute = FileToolRoute.RECYCLE_BIN },
                                            onOpenInstalledApps = { activeToolRoute = FileToolRoute.INSTALLED_APPS },
                                            onOpenSafFolder = { uri, label ->
                                                viewModel.fileTools.openSafFolder(uri, label)
                                            },
                                            onLinkExternalFolder = onLaunchLinkExternalFolder,
                                            onRequestStoragePermission = onRequestStoragePermission,
                                            onDismissStorageBanner = { viewModel.dismissStoragePromptBanner() },
                                            onOpenDeviceBrowser = { viewModel.fileTools.openDeviceBrowser() },
                                            onOpenDeviceFolder = { filePath ->
                                                val parent = File(filePath).parentFile
                                                viewModel.fileTools.openDeviceBrowser(parent)
                                            },
                                            onRefreshDeviceScan = { viewModel.refreshDeviceStorage(forceRefresh = true) },
                                            onCancelDeviceScan = { viewModel.cancelDeviceScan() },
                                            requestedDiscoveredFilter = requestedDiscoveredFilter,
                                            onClearRequestedDiscoveredFilter = { requestedDiscoveredFilter = null },
                                            onOpenPrivateFolder = { activeToolRoute = FileToolRoute.PRIVATE_FOLDER }
                                        )
                                        LibraryTab.SETTINGS -> SettingsScreen(
                                            state = state,
                                            onSetThemeMode = { viewModel.setThemeMode(it) },
                                            onUpdatePreferences = { viewModel.updatePreferences(it) },
                                            onClearCache = { viewModel.clearCache() },
                                            onClearPlaybackHistory = { viewModel.clearPlaybackHistory() },
                                            onSyncLinkedFolders = { viewModel.syncLinkedFolders() },
                                            onUnlinkFolder = { viewModel.unlinkExternalFolder(it) },
                                            onLinkFolderClick = onLaunchLinkExternalFolder,
                                            onRequestStoragePermission = onRequestStoragePermission,
                                            onRefreshDeviceScan = { viewModel.refreshDeviceStorage(forceRefresh = true) }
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

            // Shared Device Storage Folder Browser overlay
            if (deviceBrowserState.isOpen && activeToolRoute == null && activeViewer == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .safeDrawingPadding()
                ) {
                    DeviceBrowserScreen(
                        state = deviceBrowserState,
                        permissionStatus = state.storagePermissionStatus,
                        onRequestStoragePermission = onRequestStoragePermission,
                        onNavigateInto = viewModel.fileTools::navigateDeviceInto,
                        onNavigateBreadcrumb = viewModel.fileTools::navigateDeviceBreadcrumb,
                        onNavigateUp = { viewModel.fileTools.navigateDeviceUp() },
                        onSwitchRoot = viewModel.fileTools::switchDeviceRoot,
                        onRefresh = viewModel.fileTools::refreshCurrentDeviceDirectory,
                        onSetSort = viewModel.fileTools::setDeviceBrowserSort,
                        onLoadMore = viewModel.fileTools::loadMoreDeviceBrowserItems,
                        onCreateFolder = viewModel.fileTools::createDeviceFolder,
                        onRenameNode = viewModel.fileTools::renameDeviceNode,
                        onCopyPaths = viewModel.fileTools::copyDevicePaths,
                        onMovePaths = viewModel.fileTools::moveDevicePaths,
                        onDeletePaths = viewModel.fileTools::deleteDevicePaths,
                        onCopyToAppLibrary = { entry ->
                            viewModel.copyItems(setOf(entry.id), ROOT_FOLDER_ID)
                        },
                        onOpenFile = openEntryWithPermissions,
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onShareFiles = ::shareEntries,
                        onComputeSha256 = { entry -> viewModel.computeFileSha256(entry.id) },
                        loadThumbnail = viewModel.fileTools::loadThumbnail,
                        listSubdirectories = viewModel.fileTools::listSubdirectoriesForPicker,
                        onClose = viewModel.fileTools::closeDeviceBrowser,
                        onCompressZip = { entry, zipName ->
                            viewModel.fileTools.createZipInLibrary(
                                entryIds = setOf(entry.id),
                                zipName = zipName,
                                targetFolderId = ROOT_FOLDER_ID,
                                extraEntries = listOf(entry)
                            )
                        },
                        onAddToPlaylist = { entry ->
                            shellPlaylistTargetId = entry.id
                        }
                    )
                }
            }

            // Linked SAF / SD / USB browser overlay
            if (safBrowserState.treeUri != null && activeToolRoute == null && activeViewer == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .safeDrawingPadding()
                ) {
                    SafBrowserScreen(
                        state = safBrowserState,
                        onNavigateInto = viewModel.fileTools::navigateSafInto,
                        onNavigateBreadcrumb = viewModel.fileTools::navigateSafToBreadcrumb,
                        onRefresh = viewModel.fileTools::refreshCurrentSafDirectory,
                        onCreateSubfolder = viewModel.fileTools::createSafSubfolder,
                        onRenameNode = viewModel.fileTools::renameSafNode,
                        onDeleteNode = viewModel.fileTools::deleteSafNode,
                        onImportToLibrary = { uri -> viewModel.importFiles(listOf(uri), ROOT_FOLDER_ID) },
                        onClose = viewModel.fileTools::closeSafBrowser,
                        onOpenNode = { node ->
                            val typeInfo = FileTypeRegistry.classify(node.name, node.mimeType)
                            val entry = FileEntry(
                                id = "saf_${node.uriString.hashCode()}",
                                name = node.name,
                                category = node.category,
                                mimeType = node.mimeType ?: typeInfo.mimeType,
                                sizeBytes = node.sizeBytes,
                                modifiedAt = node.modifiedAt,
                                externalUri = node.uriString,
                                sourceTreeUri = node.treeUriString
                            )
                            openEntryWithPermissions(entry)
                        }
                    )
                }
            }

            // Phase 2 File Tools & Storage Management Screens
            activeToolRoute?.let { route ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .safeDrawingPadding()
                ) {
                    when (route) {
                        FileToolRoute.STORAGE_DASHBOARD -> StorageDashboardScreen(
                            overview = storageOverview,
                            recycleBinCount = state.recycleBin.size,
                            onRefresh = viewModel.fileTools::refreshStorageOverview,
                            onOpenLargeFiles = { activeToolRoute = FileToolRoute.LARGE_FILES },
                            onOpenDuplicates = { activeToolRoute = FileToolRoute.DUPLICATES },
                            onOpenOldMedia = { activeToolRoute = FileToolRoute.OLD_MEDIA },
                            onOpenRecycleBin = { activeToolRoute = FileToolRoute.RECYCLE_BIN },
                            onOpenInstalledApps = { activeToolRoute = FileToolRoute.INSTALLED_APPS },
                            onOpenCategory = { cat ->
                                requestedCategoryFilter = cat
                                currentTabName = LibraryTab.FILES.name
                                activeToolRoute = null
                            },
                            onBack = { activeToolRoute = null },
                            permissionStatus = state.storagePermissionStatus,
                            onRequestStoragePermission = onRequestStoragePermission,
                            onOpenDeviceBrowser = {
                                activeToolRoute = null
                                viewModel.fileTools.openDeviceBrowser()
                            },
                            onOpenDiscoveredFilter = { filter ->
                                requestedDiscoveredFilter = filter
                                currentTabName = LibraryTab.FILES.name
                                activeToolRoute = null
                            },
                            onOpenCandidate = { candidate ->
                                val match = state.allAccessibleFiles.find {
                                    it.id == candidate.id ||
                                        (candidate.localFilePath != null && it.deviceFilePath == candidate.localFilePath)
                                }
                                if (match != null) {
                                    activeToolRoute = null
                                    openEntryWithPermissions(match)
                                }
                            }
                        )
                        FileToolRoute.LARGE_FILES -> LargeFilesScreen(
                            state = largeFilesState,
                            libraryState = state,
                            loadThumbnail = viewModel.fileTools::loadCandidateThumbnail,
                            onScan = viewModel.fileTools::scanLargeFiles,
                            onOpenCandidate = { entry ->
                                activeToolRoute = null
                                openEntryWithPermissions(entry)
                            },
                            onMoveSelected = { ids, targetId -> viewModel.moveItems(ids, targetId) },
                            onDeleteSelected = { ids -> viewModel.deleteItems(ids) },
                            onBack = { activeToolRoute = null }
                        )
                        FileToolRoute.DUPLICATES -> DuplicatesScreen(
                            state = duplicatesState,
                            libraryState = state,
                            history = state.duplicateHistory,
                            loadThumbnail = viewModel.fileTools::loadCandidateThumbnail,
                            onStartScan = viewModel.fileTools::startDuplicateScan,
                            onCancelScan = viewModel.fileTools::cancelDuplicateScan,
                            onOpenCandidate = { entry ->
                                activeToolRoute = null
                                openEntryWithPermissions(entry)
                            },
                            onDeleteSelectedCopies = { ids -> viewModel.deleteItems(ids) },
                            onBack = { activeToolRoute = null }
                        )
                        FileToolRoute.OLD_MEDIA -> OldMediaScreen(
                            state = oldMediaState,
                            libraryState = state,
                            loadThumbnail = viewModel.fileTools::loadCandidateThumbnail,
                            onScan = viewModel.fileTools::scanOldMedia,
                            onOpenCandidate = { entry ->
                                activeToolRoute = null
                                openEntryWithPermissions(entry)
                            },
                            onMoveSelected = { ids, targetId -> viewModel.moveItems(ids, targetId) },
                            onDeleteSelected = { ids -> viewModel.deleteItems(ids) },
                            onBack = { activeToolRoute = null }
                        )
                        FileToolRoute.RECYCLE_BIN -> RecycleBinScreen(
                            entries = state.recycleBin,
                            onRestore = { ids -> viewModel.restoreFromRecycleBin(ids) },
                            onDeletePermanently = { ids -> viewModel.deletePermanentlyFromRecycleBin(ids) },
                            onEmptyBin = { viewModel.emptyRecycleBin() },
                            onBack = { activeToolRoute = null }
                        )
                        FileToolRoute.INSTALLED_APPS -> InstalledAppsScreen(
                            state = installedAppsState,
                            installedAppsRepo = viewModel.installedAppsRepo,
                            onRefresh = viewModel.fileTools::loadInstalledApps,
                            onToast = viewModel::showToast,
                            onBack = { activeToolRoute = null }
                        )
                        FileToolRoute.PRIVATE_FOLDER -> PrivateFolderScreen(
                            onBack = { activeToolRoute = null }
                        )
                    }
                }
            }

            // Document, Image, Text, Archive, and APK Viewers
            when (val viewer = activeViewer) {
                is ActiveFileViewer.Pdf -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .safeDrawingPadding()
                    ) {
                        PdfViewerScreen(
                            entry = viewer.entry,
                            uri = viewer.uri,
                            onSaveReadingState = { page, bookmarks ->
                                viewModel.savePdfState(viewer.entry.id, page, bookmarks)
                            },
                            onClose = viewModel.fileTools::closeViewer
                        )
                    }
                }
                is ActiveFileViewer.Text -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .safeDrawingPadding()
                    ) {
                        TextViewerScreen(
                            entry = viewer.entry,
                            uri = viewer.uri,
                            isRtf = viewer.isRtf,
                            onToast = viewModel::showToast,
                            onClose = viewModel.fileTools::closeViewer
                        )
                    }
                }
                is ActiveFileViewer.Image -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .safeDrawingPadding()
                    ) {
                        ImageViewerScreen(
                            entry = viewer.entry,
                            uri = viewer.uri,
                            onClose = viewModel.fileTools::closeViewer
                        )
                    }
                }
                is ActiveFileViewer.Archive -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .safeDrawingPadding()
                    ) {
                        ArchiveManagerScreen(
                            title = viewer.title,
                            archiveUri = viewer.uri,
                            state = archiveState,
                            libraryState = state,
                            onPreviewEntry = { entryPath ->
                                viewModel.fileTools.previewZipEntry(viewer.uri, entryPath)
                            },
                            onDismissPreview = viewModel.fileTools::dismissZipPreview,
                            onExtractToFolder = { targetFolderId, strategy ->
                                viewModel.fileTools.extractArchiveToLibrary(viewer.uri, targetFolderId, strategy)
                            },
                            onCancelOperation = viewModel.fileTools::cancelArchiveJob,
                            onClose = viewModel.fileTools::closeViewer
                        )
                    }
                }
                is ActiveFileViewer.Apk -> {
                    ApkInspectorDialog(
                        entry = viewer.entry,
                        info = viewer.info,
                        onOpenExternal = { openExternal(viewer.entry) },
                        onDismiss = viewModel.fileTools::closeViewer
                    )
                }
                is ActiveFileViewer.ExternalFallback -> {
                    val canOpenExternal by produceState(
                        initialValue = true,
                        key1 = viewer.entry.id,
                        key2 = viewer.entry.externalUri
                    ) {
                        value = withContext(Dispatchers.IO) {
                            viewModel.fileTools.buildExternalOpenIntent(viewer.entry) != null
                        }
                    }
                    ExternalViewerFallbackDialog(
                        entry = viewer.entry,
                        canOpenExternal = canOpenExternal,
                        onOpenExternal = { openExternal(viewer.entry) },
                        onDismiss = viewModel.fileTools::closeViewer
                    )
                }
                null -> {}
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
                onSetSleepTimer = { viewModel.setSleepTimer(it) },
                onCancelSleepTimer = { viewModel.cancelSleepTimer() },
                onToggleAbLoopPoint = { viewModel.toggleAbLoopPoint() },
                onClearAbLoop = { viewModel.clearAbLoop() },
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
                onAddBookmark = { viewModel.toggleCurrentPlaybackBookmark() },
                onRetry = { viewModel.retryCurrentPlayback() },
                onSkipAfterError = { viewModel.skipAfterError() }
            )
        }

        if (hasFullscreenOverlay) {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .safeDrawingPadding()
            )
        }

        importSheetTargetFolder?.let { targetFolder ->
            ImportBottomSheet(
                onDismiss = { importSheetTargetFolder = null },
                onPickPhotosAndVideos = { onLaunchPhotoPicker(targetFolder) },
                onBrowseDeviceStorage = { viewModel.fileTools.openDeviceBrowser() },
                onImportFolderCopy = { onLaunchFolderCopyPicker(targetFolder) },
                onLinkExternalFolder = onLaunchLinkExternalFolder
            )
        }

        if (importing) {
            ImportingProgressDialog(onCancel = { viewModel.cancelImport() })
        }

        categoryDetailsItem?.let { item ->
            DetailsBottomSheet(
                item = item,
                onDismiss = { categoryDetailsItem = null }
            )
        }

        categoryRenameItem?.let { item ->
            val initialBase = item.name.substringBeforeLast('.', item.name)
            TextPromptDialog(
                title = "Rename media",
                label = "New name",
                initialValue = initialBase,
                onCancel = { categoryRenameItem = null },
                onSave = { newName ->
                    val id = item.id
                    categoryRenameItem = null
                    viewModel.renameItem(id, newName)
                }
            )
        }

        categoryMoveItem?.let { item ->
            MoveToFolderDialog(
                folders = state.folders,
                folderPathProvider = { state.folderPath(it) },
                onCancel = { categoryMoveItem = null },
                onSelect = { folderId ->
                    val id = item.id
                    categoryMoveItem = null
                    viewModel.moveItems(setOf(id), folderId)
                }
            )
        }

        categoryDeleteItem?.let { item ->
            ConfirmDialog(
                title = if (item.isDeviceFile) "Delete ${item.name} permanently?" else "Delete ${item.name}?",
                message = when {
                    item.isLinkedExternal -> "This unlinks the external file reference without deleting the original file."
                    item.isDeviceFile -> "This permanently removes the file from shared device storage."
                    else -> "This moves the file to PD PLAYER's Recycle Bin."
                },
                confirmLabel = if (item.isDeviceFile) "Delete" else if (item.isLinkedExternal) "Unlink" else "Move to Bin",
                isDestructive = true,
                onCancel = { categoryDeleteItem = null },
                onConfirm = {
                    val id = item.id
                    categoryDeleteItem = null
                    viewModel.deleteItems(setOf(id))
                }
            )
        }

        shellPlaylistTargetId?.let { targetId ->
            AddToPlaylistDialog(
                playlists = state.playlists,
                onCancel = { shellPlaylistTargetId = null },
                onSelectPlaylist = { playlistId ->
                    shellPlaylistTargetId = null
                    viewModel.addToPlaylist(playlistId, targetId)
                },
                onCreateNew = {
                    showNewShellPlaylistDialog = true
                }
            )
        }

        if (showNewShellPlaylistDialog) {
            val targetId = shellPlaylistTargetId
            TextPromptDialog(
                title = "New playlist",
                label = "Playlist name",
                onCancel = { showNewShellPlaylistDialog = false },
                onSave = { name ->
                    showNewShellPlaylistDialog = false
                    shellPlaylistTargetId = null
                    viewModel.createPlaylist(
                        name = name,
                        initialIds = if (targetId != null) listOf(targetId) else emptyList()
                    )
                }
            )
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
