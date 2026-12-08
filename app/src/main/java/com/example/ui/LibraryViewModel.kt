package com.example.ui

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.DeviceFileIndex
import com.example.data.DocumentHelper
import com.example.data.InstalledAppsRepository
import com.example.data.LibraryRepository
import com.example.data.LibraryState
import com.example.data.PlaybackGestures
import com.example.data.StoragePermissionHelper
import com.example.data.SubtitleCue
import com.example.data.SubtitleParser
import com.example.model.AspectRatioMode
import com.example.model.DeviceCollectionFilter
import com.example.model.DeviceDirectoryNode
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.ImportSummary
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.ROOT_FOLDER_ID
import com.example.model.RepeatMode
import com.example.model.ScannedFileCandidate
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import com.example.model.ViewerCapability
import com.example.player.PlaybackErrorMapper
import com.example.player.PlaybackService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class MediaTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val detail: String,
    val isSelected: Boolean,
    val isSupported: Boolean
)

data class PlayerUiState(
    val isOpen: Boolean = false,
    val queue: List<MediaItem> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT,
    val audioTracks: List<MediaTrackOption> = emptyList(),
    val subtitleTracks: List<MediaTrackOption> = emptyList(),
    val externalSubtitles: List<SubtitleCue> = emptyList(),
    val externalSubtitleName: String? = null,
    val subtitleOffsetMs: Long = 0L,
    val activeSubtitleText: String? = null,
    val videoAspectRatio: Float = 16f / 9f,
    val errorMessage: String? = null
) {
    val currentItem: MediaItem?
        get() = queue.getOrNull(currentIndex)
}

data class DeviceFilesUiState(
    val items: List<FileEntry> = emptyList(),
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val collection: DeviceCollectionFilter = DeviceCollectionFilter.ALL,
    val query: String = "",
    val sortField: SortField = SortField.DATE_MODIFIED,
    val sortDirection: SortDirection = SortDirection.DESC,
    val favoritesOnly: Boolean = false,
    val openedRecentOnly: Boolean = false
)

data class DeviceBrowserUiState(
    val currentPath: String = "",
    val roots: List<String> = emptyList(),
    val breadcrumbs: List<String> = emptyList(),
    val directories: List<DeviceDirectoryNode> = emptyList(),
    val files: List<FileEntry> = emptyList(),
    val isLoading: Boolean = false,
    val isProtectedBlocked: Boolean = false,
    val protectedReason: String? = null,
    val showHidden: Boolean = false,
    val sortField: SortField = SortField.NAME,
    val sortDirection: SortDirection = SortDirection.ASC
)

class LibraryViewModel internal constructor(
    application: Application,
    autoConnectMediaController: Boolean
) : AndroidViewModel(application) {

    constructor(application: Application) : this(application, true)

    private val repository = LibraryRepository(application)
    val libraryState: StateFlow<LibraryState> = repository.state
    val installedAppsRepo: InstalledAppsRepository = repository.installedAppsRepo

    private val _playerState = MutableStateFlow(PlayerUiState())
    val playerState: StateFlow<PlayerUiState> = _playerState.asStateFlow()

    private val _deviceFilesState = MutableStateFlow(DeviceFilesUiState())
    val deviceFilesState: StateFlow<DeviceFilesUiState> = _deviceFilesState.asStateFlow()

    private val _deviceBrowserState = MutableStateFlow(DeviceBrowserUiState())
    val deviceBrowserState: StateFlow<DeviceBrowserUiState> = _deviceBrowserState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    val fileTools: FileToolsDelegate = FileToolsDelegate(
        application = application,
        repository = repository,
        scope = viewModelScope,
        showToast = { msg -> showToast(msg) }
    )

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val _controllerFlow = MutableStateFlow<MediaController?>(null)
    val controllerFlow: StateFlow<MediaController?> = _controllerFlow.asStateFlow()

    private var tickerJob: Job? = null
    private var activeImportJob: Job? = null
    private var activeDeviceScanJob: Job? = null
    private var hasAutoScannedThisSession = false
    private var lastPersistedPositionTick = 0L
    private var pendingResumeSeekMs: Long? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playerState.value = _playerState.value.copy(isPlaying = isPlaying)
            if (!isPlaying) {
                persistCurrentPosition(force = true)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val controller = _controllerFlow.value ?: return
            val isLoading = playbackState == Player.STATE_BUFFERING
            val dur = controller.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: _playerState.value.durationMs
            if (playbackState == Player.STATE_READY) {
                pendingResumeSeekMs?.let { target ->
                    pendingResumeSeekMs = null
                    val validTarget = PlaybackGestures.resumePositionForMedia(target, dur)
                    if (validTarget != null) {
                        controller.seekTo(validTarget)
                    }
                }
                val item = _playerState.value.currentItem
                if (item != null && dur > 0L) {
                    viewModelScope.launch { repository.recordOpened(item.id, dur) }
                }
            }
            _playerState.value = _playerState.value.copy(
                isLoading = isLoading,
                durationMs = dur,
                positionMs = controller.currentPosition.coerceAtLeast(0L)
            )
        }

        override fun onMediaItemTransition(mediaItem: Media3Item?, reason: Int) {
            val controller = _controllerFlow.value ?: return
            val newIndex = controller.currentMediaItemIndex
            val queue = _playerState.value.queue
            val prefs = libraryState.value.preferences

            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                !prefs.autoPlayNext &&
                _playerState.value.repeatMode == RepeatMode.OFF
            ) {
                controller.pause()
            }

            if (newIndex in queue.indices) {
                val active = queue[newIndex]
                val resume = if (prefs.autoResume) {
                    PlaybackGestures.resumePositionForMedia(active.resumeMs, active.durationMs)
                } else {
                    null
                }
                pendingResumeSeekMs = resume
                _playerState.value = _playerState.value.copy(
                    currentIndex = newIndex,
                    durationMs = active.durationMs,
                    positionMs = resume ?: 0L,
                    externalSubtitles = emptyList(),
                    externalSubtitleName = null,
                    subtitleOffsetMs = 0L,
                    activeSubtitleText = null,
                    errorMessage = null
                )
                viewModelScope.launch { repository.recordOpened(active.id, active.durationMs) }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            extractTrackOptions(tracks)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                if (ratio.isFinite() && ratio > 0.2f && ratio < 5f) {
                    _playerState.value = _playerState.value.copy(videoAspectRatio = ratio)
                }
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            if (_playerState.value.externalSubtitles.isNotEmpty()) return
            val combined = cueGroup.cues
                .mapNotNull { it.text?.toString()?.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
                .ifEmpty { null }
            _playerState.value = _playerState.value.copy(activeSubtitleText = combined)
        }

        override fun onPlayerError(error: PlaybackException) {
            _playerState.value = _playerState.value.copy(
                isLoading = false,
                isPlaying = false,
                errorMessage = PlaybackErrorMapper.messageFor(error)
            )
        }
    }

    init {
        viewModelScope.launch {
            repository.initialize()
            val prefs = repository.state.value.preferences
            _playerState.value = _playerState.value.copy(speed = prefs.defaultSpeed)
            if (prefs.autoSyncLinkedFolders && repository.state.value.linkedFolders.isNotEmpty()) {
                repository.syncLinkedFolders()
            }
            refreshStoragePermissionStatus(wasExplicitRequest = false)
        }
        if (autoConnectMediaController) {
            connectMediaController()
        }
    }

    private fun connectMediaController() {
        val context = getApplication<Application>()
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val controller = future.get()
                controller.addListener(playerListener)
                _controllerFlow.value = controller
            } catch (_: Exception) {
                // Service binding retry on playback open if needed
            }
        }, ContextCompat.getMainExecutor(context))
    }

    suspend fun loadThumbnail(item: MediaItem): Bitmap? {
        if (!libraryState.value.preferences.thumbnailsEnabled) return null
        repository.thumbnailCache.getCachedBitmap(item.id)?.let { return it }
        val uri = withContext(Dispatchers.IO) { repository.resolvePlayableUri(item) }
        val bitmap = repository.thumbnailCache.getOrLoadThumbnail(item, uri)
        if (bitmap != null) {
            repository.refreshCacheStats()
        }
        return bitmap
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun updatePreferences(transform: (UserPreferences) -> UserPreferences) {
        viewModelScope.launch {
            repository.updatePreferences(transform)
            syncStorageWatcher()
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val bytes = repository.clearCache()
            _toastMessage.value = if (bytes > 0L) {
                "Cleared cached thumbnails and temporary files."
            } else {
                "Cache is already empty."
            }
        }
    }

    fun clearPlaybackHistory() {
        viewModelScope.launch {
            repository.clearPlaybackHistory()
            loadDeviceFilesPage(reset = true)
            _toastMessage.value = "Playback history and saved resume positions cleared."
        }
    }

    fun refreshStoragePermissionStatus(wasExplicitRequest: Boolean = false) {
        viewModelScope.launch {
            val previouslyGranted = repository.state.value.permissionStatus.isGranted
            val status = repository.refreshStoragePermissionStatus(wasExplicitRequest)
            if (status.isGranted) {
                syncStorageWatcher()
                if (!previouslyGranted || (!hasAutoScannedThisSession && repository.state.value.deviceStats.totalFiles == 0)) {
                    hasAutoScannedThisSession = true
                    startDeviceScan(incremental = true)
                } else {
                    loadDeviceFilesPage(reset = true)
                    fileTools.refreshStorageOverview()
                    if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                        refreshCurrentDeviceDirectory()
                    }
                }
            } else {
                repository.deviceScanner.stopWatching()
                _deviceFilesState.value = DeviceFilesUiState()
                if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                    _deviceBrowserState.value = DeviceBrowserUiState(
                        isProtectedBlocked = true,
                        protectedReason = status.explanation
                    )
                }
                fileTools.refreshStorageOverview()
            }
        }
    }

    private fun syncStorageWatcher() {
        val state = repository.state.value
        if (state.permissionStatus.isGranted && state.preferences.autoWatchStorageChanges) {
            repository.deviceScanner.startWatching {
                if (activeDeviceScanJob?.isActive != true) {
                    startDeviceScan(incremental = true)
                }
            }
        } else {
            repository.deviceScanner.stopWatching()
        }
    }

    fun startDeviceScan(incremental: Boolean = true) {
        if (!repository.state.value.permissionStatus.isGranted &&
            !StoragePermissionHelper.hasFullStoragePermission(getApplication())
        ) {
            refreshStoragePermissionStatus()
            return
        }
        activeDeviceScanJob?.cancel()
        activeDeviceScanJob = viewModelScope.launch {
            try {
                repository.scanDeviceStorage(incremental = incremental)
                loadDeviceFilesPage(reset = true)
                fileTools.refreshStorageOverview()
                if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                    refreshCurrentDeviceDirectory()
                }
            } catch (_: CancellationException) {
                loadDeviceFilesPage(reset = true)
            } catch (e: Exception) {
                showToast("Storage scan failed: ${e.message ?: "Error"}")
            }
        }
    }

    fun cancelDeviceScan() {
        activeDeviceScanJob?.cancel()
        activeDeviceScanJob = null
    }

    fun updateDeviceFileQuery(
        collection: DeviceCollectionFilter = _deviceFilesState.value.collection,
        query: String = _deviceFilesState.value.query,
        sortField: SortField = _deviceFilesState.value.sortField,
        sortDirection: SortDirection = _deviceFilesState.value.sortDirection,
        favoritesOnly: Boolean = _deviceFilesState.value.favoritesOnly,
        openedRecentOnly: Boolean = _deviceFilesState.value.openedRecentOnly
    ) {
        _deviceFilesState.value = _deviceFilesState.value.copy(
            collection = collection,
            query = query,
            sortField = sortField,
            sortDirection = sortDirection,
            favoritesOnly = favoritesOnly,
            openedRecentOnly = openedRecentOnly
        )
        loadDeviceFilesPage(reset = true)
    }

    fun loadNextDeviceFilesPage() {
        val cur = _deviceFilesState.value
        if (cur.isLoading || !cur.hasMore) return
        loadDeviceFilesPage(reset = false)
    }

    private fun loadDeviceFilesPage(reset: Boolean) {
        viewModelScope.launch {
            val cur = _deviceFilesState.value
            val offset = if (reset) 0 else cur.items.size
            _deviceFilesState.value = cur.copy(isLoading = true)
            try {
                val (page, total) = repository.queryDeviceFilesPage(
                    collection = cur.collection,
                    query = cur.query,
                    sortField = cur.sortField,
                    sortDirection = cur.sortDirection,
                    favoritesOnly = cur.favoritesOnly,
                    openedRecentOnly = cur.openedRecentOnly,
                    limit = DeviceFileIndex.DEFAULT_PAGE_SIZE,
                    offset = offset
                )
                val merged = if (reset) page else (cur.items + page).distinctBy { it.id }
                _deviceFilesState.value = _deviceFilesState.value.copy(
                    items = merged,
                    totalCount = total,
                    hasMore = merged.size < total && page.isNotEmpty(),
                    isLoading = false
                )
            } catch (_: Exception) {
                _deviceFilesState.value = _deviceFilesState.value.copy(isLoading = false)
            }
        }
    }

    fun openDeviceDirectory(path: String? = null) {
        viewModelScope.launch {
            val prev = _deviceBrowserState.value
            _deviceBrowserState.value = prev.copy(isLoading = true)
            val roots = withContext(Dispatchers.IO) {
                repository.deviceScanner.availableRoots().map { it.absolutePath }
            }
            val listing = repository.browseDeviceDirectory(path, showHidden = prev.showHidden)
            val sortedDirs = sortDirectoryNodes(listing.directories, prev.sortField, prev.sortDirection)
            val sortedFiles = sortFileEntries(listing.files, prev.sortField, prev.sortDirection)
            val breadcrumbs = buildDeviceBreadcrumbs(listing.currentPath, roots)
            _deviceBrowserState.value = prev.copy(
                currentPath = listing.currentPath,
                roots = roots,
                breadcrumbs = breadcrumbs,
                directories = sortedDirs,
                files = sortedFiles,
                isLoading = false,
                isProtectedBlocked = listing.isProtectedBlocked,
                protectedReason = listing.protectedReason
            )
        }
    }

    fun navigateDeviceUp(): Boolean {
        val cur = _deviceBrowserState.value
        if (cur.currentPath.isBlank()) return false
        val isRoot = cur.roots.any { it == cur.currentPath }
        if (isRoot) return false
        val parent = java.io.File(cur.currentPath).parentFile?.absolutePath ?: return false
        val withinRoots = cur.roots.any { root ->
            parent == root || parent.startsWith("$root/") || cur.currentPath.startsWith("$root/")
        }
        if (!withinRoots) return false
        openDeviceDirectory(parent)
        return true
    }

    fun refreshCurrentDeviceDirectory() {
        val curPath = _deviceBrowserState.value.currentPath.takeIf { it.isNotBlank() }
        openDeviceDirectory(curPath)
    }

    fun toggleShowHiddenDeviceFiles() {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(
            showHidden = !_deviceBrowserState.value.showHidden
        )
        refreshCurrentDeviceDirectory()
    }

    fun updateDeviceBrowserSort(field: SortField, direction: SortDirection) {
        val cur = _deviceBrowserState.value
        _deviceBrowserState.value = cur.copy(
            sortField = field,
            sortDirection = direction,
            directories = sortDirectoryNodes(cur.directories, field, direction),
            files = sortFileEntries(cur.files, field, direction)
        )
    }

    suspend fun listPickerSubdirectories(path: String): List<DeviceDirectoryNode> {
        return repository.browseDeviceDirectory(path, showHidden = false).directories.filter { !it.isProtected && it.isReadable }
    }

    fun createDeviceFolder(name: String) {
        val parent = _deviceBrowserState.value.currentPath.takeIf { it.isNotBlank() } ?: return
        runLibraryAction {
            val created = repository.createDeviceFolder(parent, name)
            refreshCurrentDeviceDirectory()
            showToast("Created folder ${created.name}")
        }
    }

    fun createDeviceTextFile(fileName: String, content: String) {
        val parent = _deviceBrowserState.value.currentPath.takeIf { it.isNotBlank() } ?: return
        runLibraryAction {
            val created = repository.createDeviceTextFile(parent, fileName, content)
            loadDeviceFilesPage(reset = true)
            fileTools.refreshStorageOverview()
            refreshCurrentDeviceDirectory()
            showToast("Created ${created.name}")
        }
    }

    fun renameDeviceEntry(entry: FileEntry, newName: String) {
        runLibraryAction {
            val renamed = repository.renameDeviceEntry(entry, newName)
            loadDeviceFilesPage(reset = true)
            fileTools.refreshStorageOverview()
            if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                refreshCurrentDeviceDirectory()
            }
            showToast("Renamed to ${renamed.name}")
        }
    }

    fun renameDeviceDirectory(dir: DeviceDirectoryNode, newName: String) {
        runLibraryAction {
            val renamed = repository.renameDeviceDirectory(dir.path, newName)
            loadDeviceFilesPage(reset = true)
            fileTools.refreshStorageOverview()
            refreshCurrentDeviceDirectory()
            showToast("Renamed to ${renamed.name}")
        }
    }

    fun copyDeviceEntries(entries: List<FileEntry>, targetDirPath: String) {
        runLibraryAction {
            val count = repository.copyDeviceEntries(entries, targetDirPath)
            loadDeviceFilesPage(reset = true)
            fileTools.refreshStorageOverview()
            if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                refreshCurrentDeviceDirectory()
            }
            showToast("Copied $count ${if (count == 1) "file" else "files"}.")
        }
    }

    fun moveDeviceEntries(entries: List<FileEntry>, targetDirPath: String) {
        runLibraryAction {
            val count = repository.moveDeviceEntries(entries, targetDirPath)
            loadDeviceFilesPage(reset = true)
            fileTools.refreshStorageOverview()
            if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                refreshCurrentDeviceDirectory()
            }
            showToast("Moved $count ${if (count == 1) "file" else "files"}.")
        }
    }

    fun deleteDeviceEntries(entries: List<FileEntry>) {
        runLibraryAction {
            val count = repository.deleteDeviceEntries(entries)
            fileTools.removeDeletedIdsFromScanResults(entries.map { it.id }.toSet())
            loadDeviceFilesPage(reset = true)
            fileTools.refreshStorageOverview()
            if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                refreshCurrentDeviceDirectory()
            }
            showToast("Deleted $count ${if (count == 1) "file" else "files"}.")
        }
    }

    fun deleteDeviceDirectory(dir: DeviceDirectoryNode) {
        runLibraryAction {
            val ok = repository.deleteDeviceDirectory(dir.path)
            loadDeviceFilesPage(reset = true)
            fileTools.refreshStorageOverview()
            refreshCurrentDeviceDirectory()
            if (ok) showToast("Deleted ${dir.name}")
        }
    }

    private fun buildDeviceBreadcrumbs(currentPath: String, roots: List<String>): List<String> {
        if (currentPath.isBlank()) return emptyList()
        val matchingRoot = roots.filter { currentPath == it || currentPath.startsWith("$it/") }
            .maxByOrNull { it.length } ?: return listOf(currentPath)
        val crumbs = mutableListOf(matchingRoot)
        if (currentPath.length > matchingRoot.length) {
            val tail = currentPath.removePrefix(matchingRoot).trimStart('/')
            var accum = matchingRoot
            for (part in tail.split('/').filter { it.isNotBlank() }) {
                accum = "$accum/$part"
                crumbs.add(accum)
            }
        }
        return crumbs
    }

    private fun sortDirectoryNodes(
        dirs: List<DeviceDirectoryNode>,
        field: SortField,
        direction: SortDirection
    ): List<DeviceDirectoryNode> {
        val sorted = when (field) {
            SortField.NAME, SortField.TYPE -> dirs.sortedBy { it.name.lowercase(Locale.ROOT) }
            SortField.DATE_MODIFIED -> dirs.sortedBy { it.modifiedAt }
            SortField.SIZE -> dirs.sortedBy { it.childFileCount + it.childDirCount }
        }
        return if (direction == SortDirection.DESC && field != SortField.NAME && field != SortField.TYPE) {
            sorted.reversed()
        } else if (direction == SortDirection.DESC && (field == SortField.NAME || field == SortField.TYPE)) {
            sorted.reversed()
        } else {
            sorted
        }
    }

    private fun sortFileEntries(
        files: List<FileEntry>,
        field: SortField,
        direction: SortDirection
    ): List<FileEntry> {
        val sorted = when (field) {
            SortField.NAME -> files.sortedBy { it.name.lowercase(Locale.ROOT) }
            SortField.DATE_MODIFIED -> files.sortedBy { it.modifiedAt }
            SortField.SIZE -> files.sortedBy { it.sizeBytes }
            SortField.TYPE -> files.sortedBy { FileTypeRegistry.extensionOf(it.name) }
        }
        return if (direction == SortDirection.DESC) sorted.reversed() else sorted
    }

    fun cancelImport() {
        activeImportJob?.cancel()
        activeImportJob = null
        _importing.value = false
    }

    fun importFiles(uris: List<Uri>, folderId: String = ROOT_FOLDER_ID) {
        if (uris.isEmpty()) return
        activeImportJob?.cancel()
        activeImportJob = viewModelScope.launch {
            _importing.value = true
            try {
                val summary = repository.importUris(uris, folderId)
                notifyImportSummary(summary)
            } catch (e: Exception) {
                _toastMessage.value = "Could not import media: ${e.message ?: "Unknown error"}"
            } finally {
                _importing.value = false
                activeImportJob = null
            }
        }
    }

    fun importFolderCopy(treeUri: Uri, folderId: String = ROOT_FOLDER_ID) {
        activeImportJob?.cancel()
        activeImportJob = viewModelScope.launch {
            _importing.value = true
            try {
                val summary = repository.importDocumentTree(treeUri, folderId)
                notifyImportSummary(summary)
            } catch (e: Exception) {
                _toastMessage.value = "Could not import folder: ${e.message ?: "Unknown error"}"
            } finally {
                _importing.value = false
                activeImportJob = null
            }
        }
    }

    fun linkExternalFolder(treeUri: Uri) {
        activeImportJob?.cancel()
        activeImportJob = viewModelScope.launch {
            _importing.value = true
            try {
                val summary = repository.linkExternalFolder(treeUri)
                if (summary.importedCount > 0) {
                    _toastMessage.value = "Linked ${summary.importedCount} media files from external folder."
                } else if (summary.issues.isNotEmpty()) {
                    _toastMessage.value = summary.issues.first().message
                } else {
                    _toastMessage.value = "Folder linked and up to date."
                }
            } catch (e: Exception) {
                _toastMessage.value = "Could not link folder: ${e.message ?: "Unknown error"}"
            } finally {
                _importing.value = false
                activeImportJob = null
            }
        }
    }

    fun syncLinkedFolders() {
        viewModelScope.launch {
            repository.syncLinkedFolders()
            _toastMessage.value = "External folders refreshed."
        }
    }

    fun unlinkExternalFolder(uri: String) {
        viewModelScope.launch {
            repository.unlinkExternalFolder(uri)
            _toastMessage.value = "External folder unlinked. Original files were kept untouched."
        }
    }

    private fun notifyImportSummary(summary: ImportSummary) {
        val parts = mutableListOf<String>()
        if (summary.cancelled) {
            parts.add("Import cancelled")
        }
        if (summary.importedCount > 0) {
            parts.add("Added ${summary.importedCount} ${if (summary.importedCount == 1) "file" else "files"}")
        }
        if (summary.skippedDuplicates > 0) {
            parts.add("skipped ${summary.skippedDuplicates} duplicate${if (summary.skippedDuplicates == 1) "" else "s"}")
        }
        if (summary.issues.isNotEmpty()) {
            parts.add("${summary.issues.size} failed")
        }
        _toastMessage.value = if (parts.isEmpty()) {
            "No supported media files were found."
        } else {
            parts.joinToString(" · ") + "."
        }
    }

    fun toggleFavorite(id: String) {
        viewModelScope.launch {
            repository.toggleFavorite(id)
            if (id.startsWith("dev_")) {
                loadDeviceFilesPage(reset = true)
                if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                    refreshCurrentDeviceDirectory()
                }
            }
        }
    }

    fun createFolder(name: String, parentId: String) {
        runLibraryAction { repository.createFolder(name, parentId) }
    }

    fun renameFolder(id: String, name: String) {
        runLibraryAction { repository.renameFolder(id, name) }
    }

    fun deleteFolder(id: String) {
        runLibraryAction { repository.deleteFolder(id) }
    }

    fun renameItem(id: String, name: String) {
        runLibraryAction {
            repository.renameItem(id, name)
            if (id.startsWith("dev_")) {
                loadDeviceFilesPage(reset = true)
                fileTools.refreshStorageOverview()
                if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                    refreshCurrentDeviceDirectory()
                }
            }
        }
    }

    fun duplicateItem(id: String) {
        runLibraryAction { repository.duplicateItem(id) }
    }

    fun moveItems(ids: Set<String>, folderId: String) {
        runLibraryAction { repository.moveItems(ids, folderId) }
    }

    fun copyItems(ids: Set<String>, folderId: String) {
        runLibraryAction {
            val count = repository.copyItems(ids, folderId)
            _toastMessage.value = "Copied $count ${if (count == 1) "file" else "files"}."
        }
    }

    fun createTextFile(fileName: String, content: String, folderId: String) {
        runLibraryAction {
            val created = repository.createTextFile(fileName, content, folderId)
            _toastMessage.value = "Created ${created.name}"
        }
    }

    fun deleteItems(ids: Set<String>) {
        runLibraryAction {
            repository.deleteItems(ids)
            fileTools.removeDeletedIdsFromScanResults(ids)
            if (ids.any { it.startsWith("dev_") }) {
                loadDeviceFilesPage(reset = true)
                fileTools.refreshStorageOverview()
                if (_deviceBrowserState.value.currentPath.isNotBlank()) {
                    refreshCurrentDeviceDirectory()
                }
            }
        }
    }

    fun restoreFromRecycleBin(recycleIds: Set<String>) {
        runLibraryAction {
            val count = repository.restoreFromRecycleBin(recycleIds)
            _toastMessage.value = "Restored $count ${if (count == 1) "item" else "items"}."
        }
    }

    fun deletePermanentlyFromRecycleBin(recycleIds: Set<String>) {
        runLibraryAction {
            repository.deleteFromRecycleBinPermanently(recycleIds)
            _toastMessage.value = "Permanently deleted."
        }
    }

    fun emptyRecycleBin() {
        runLibraryAction {
            repository.emptyRecycleBin()
            _toastMessage.value = "Recycle Bin emptied."
        }
    }

    fun savePdfState(fileId: String, page: Int, bookmarks: List<Int>) {
        viewModelScope.launch {
            repository.savePdfReadingState(fileId, page, bookmarks)
        }
    }

    suspend fun computeFileSha256(fileId: String): String? {
        return repository.computeAndCacheSha256(fileId)
    }

    fun openScannedCandidate(candidate: ScannedFileCandidate) {
        viewModelScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                candidate.libraryFileId?.let { repository.findFileEntryById(it) }
                    ?: candidate.localFilePath?.let { path ->
                        val f = java.io.File(path)
                        if (f.exists()) {
                            repository.deviceIndex.queryByPath(path) ?: FileEntry(
                                id = candidate.libraryFileId ?: candidate.id,
                                name = candidate.name,
                                category = candidate.category,
                                mimeType = candidate.mimeType,
                                sizeBytes = candidate.sizeBytes,
                                modifiedAt = candidate.modifiedAt,
                                externalPath = path
                            )
                        } else null
                    }
            }
            if (resolved != null) {
                openFileEntry(resolved)
            } else {
                showToast("This file is no longer accessible.")
            }
        }
    }

    fun openFileEntry(entry: FileEntry) {
        val kind = entry.mediaKindOrNull
        if (kind != null) {
            val folderQueue = libraryState.value.itemsFor(folderId = entry.folderId)
            val categoryQueue = libraryState.value.itemsFor(kind = kind)
            val queue = when {
                folderQueue.any { it.id == entry.id } -> folderQueue
                categoryQueue.any { it.id == entry.id } -> categoryQueue
                else -> libraryState.value.items
            }
            val idx = queue.indexOfFirst { it.id == entry.id }
            if (idx >= 0) {
                openPlayer(queue, idx)
                return
            }
            entry.toMediaItemOrNull()?.let { openPlayer(listOf(it), 0) }
            return
        }

        val uri = repository.resolveFileUri(entry)
        val typeInfo = FileTypeRegistry.classify(entry.name, entry.mimeType)
        when (typeInfo.viewerCapability) {
            ViewerCapability.IN_APP_PDF -> {
                if (uri == null) {
                    showToast("This PDF file is no longer accessible.")
                } else {
                    viewModelScope.launch { repository.recordOpened(entry.id) }
                    fileTools.openViewer(ActiveFileViewer.Pdf(entry, uri))
                }
            }
            ViewerCapability.IN_APP_IMAGE -> {
                if (uri == null) {
                    showToast("This image file is no longer accessible.")
                } else {
                    viewModelScope.launch { repository.recordOpened(entry.id) }
                    fileTools.openViewer(ActiveFileViewer.Image(entry, uri))
                }
            }
            ViewerCapability.IN_APP_TEXT -> {
                if (uri == null) {
                    showToast("This document is no longer accessible.")
                } else {
                    viewModelScope.launch { repository.recordOpened(entry.id) }
                    fileTools.openViewer(ActiveFileViewer.Text(entry, uri, isRtf = typeInfo.extension == "rtf"))
                }
            }
            ViewerCapability.IN_APP_ARCHIVE -> {
                if (uri == null) {
                    showToast("This archive is no longer accessible.")
                } else {
                    viewModelScope.launch { repository.recordOpened(entry.id) }
                    fileTools.openViewer(ActiveFileViewer.Archive(entry, uri, entry.name))
                }
            }
            ViewerCapability.IN_APP_APK_INFO -> {
                viewModelScope.launch {
                    val info = withContext(Dispatchers.IO) {
                        repository.resolveLocalFile(entry)?.let {
                            DocumentHelper.inspectApk(getApplication(), it, entry.name)
                        }
                    }
                    repository.recordOpened(entry.id)
                    fileTools.openViewer(ActiveFileViewer.Apk(entry, info))
                }
            }
            ViewerCapability.IN_APP_MEDIA -> {}
            ViewerCapability.EXTERNAL_ONLY -> {
                fileTools.openViewer(ActiveFileViewer.ExternalFallback(entry, uri))
            }
        }
    }

    fun createPlaylist(name: String, initialIds: List<String> = emptyList()) {
        runLibraryAction { repository.createPlaylist(name, initialIds) }
    }

    fun addToPlaylist(playlistId: String, itemId: String) {
        runLibraryAction {
            repository.addToPlaylist(playlistId, itemId)
            _toastMessage.value = "Added to playlist."
        }
    }

    fun removeFromPlaylist(playlistId: String, itemId: String) {
        runLibraryAction { repository.removeFromPlaylist(playlistId, itemId) }
    }

    fun deletePlaylist(playlistId: String) {
        runLibraryAction { repository.deletePlaylist(playlistId) }
    }

    private fun runLibraryAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "Action failed."
            }
        }
    }

    fun openPlayer(queue: List<MediaItem>, startIndex: Int) {
        if (queue.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, queue.lastIndex)
        val controller = _controllerFlow.value
        if (controller == null) {
            _toastMessage.value = "Player is initializing, please try again."
            connectMediaController()
            return
        }

        val prefs = libraryState.value.preferences
        val resolvedMediaItems = mutableListOf<Media3Item>()
        val validQueue = mutableListOf<MediaItem>()
        var adjustedStartIndex = 0

        for ((idx, item) in queue.withIndex()) {
            val uri = repository.resolvePlayableUri(item)
            if (uri != null) {
                if (idx == safeIndex) adjustedStartIndex = validQueue.size
                validQueue.add(item)
                val extras = Bundle().apply {
                    putString(
                        PlaybackService.EXTRA_MEDIA_KIND,
                        if (item.kind == MediaKind.VIDEO) PlaybackService.KIND_VIDEO else PlaybackService.KIND_AUDIO
                    )
                }
                val artworkUri = if (prefs.thumbnailsEnabled) {
                    repository.thumbnailCache.artworkUriIfCached(item.id)
                } else {
                    null
                }
                resolvedMediaItems.add(
                    Media3Item.Builder()
                        .setMediaId(item.id)
                        .setUri(uri)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(item.displayTitle)
                                .setArtist(item.artist ?: if (item.kind == MediaKind.AUDIO) "Unknown Artist" else null)
                                .setAlbumTitle(item.album ?: "PD PLAYER")
                                .setArtworkUri(artworkUri)
                                .setExtras(extras)
                                .build()
                        )
                        .build()
                )
            }
        }

        if (validQueue.isEmpty()) {
            val target = queue[safeIndex]
            _playerState.value = PlayerUiState(
                isOpen = true,
                queue = listOf(target),
                currentIndex = 0,
                isLoading = false,
                errorMessage = if (target.isLinkedExternal) {
                    "Permission to this external folder file was revoked or the file was moved."
                } else {
                    "This media file is no longer available in local storage."
                }
            )
            return
        }

        val startItem = validQueue[adjustedStartIndex]
        val resumeAt = if (prefs.autoResume) {
            PlaybackGestures.resumePositionForMedia(startItem.resumeMs, startItem.durationMs)
        } else {
            null
        }
        pendingResumeSeekMs = resumeAt

        val appliedSpeed = _playerState.value.speed
        controller.setMediaItems(resolvedMediaItems, adjustedStartIndex, resumeAt ?: 0L)
        controller.setPlaybackSpeed(appliedSpeed)
        controller.prepare()
        controller.play()

        _playerState.value = _playerState.value.copy(
            isOpen = true,
            queue = validQueue,
            currentIndex = adjustedStartIndex,
            isLoading = true,
            positionMs = resumeAt ?: 0L,
            durationMs = startItem.durationMs,
            audioTracks = emptyList(),
            subtitleTracks = emptyList(),
            externalSubtitles = emptyList(),
            externalSubtitleName = null,
            subtitleOffsetMs = 0L,
            activeSubtitleText = null,
            errorMessage = null
        )

        viewModelScope.launch {
            repository.recordOpened(startItem.id, startItem.durationMs)
        }
        startPositionTicker()
    }

    fun closePlayer(stopPlayback: Boolean = true) {
        persistCurrentPosition(force = true)
        tickerJob?.cancel()
        tickerJob = null
        val forceStop = stopPlayback || !libraryState.value.preferences.backgroundAudioEnabled
        if (forceStop) {
            _controllerFlow.value?.pause()
        }
        _playerState.value = _playerState.value.copy(isOpen = false)
    }

    fun reopenPlayerIfActive() {
        if (_playerState.value.queue.isNotEmpty()) {
            _playerState.value = _playerState.value.copy(isOpen = true)
            startPositionTicker()
        }
    }

    fun togglePlayPause() {
        val controller = _controllerFlow.value ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (controller.playbackState == Player.STATE_ENDED) {
                controller.seekTo(0L)
            }
            controller.play()
        }
    }

    fun seekTo(ms: Long) {
        val controller = _controllerFlow.value ?: return
        val dur = _playerState.value.durationMs
        val clamped = if (dur > 0L) ms.coerceIn(0L, dur) else ms.coerceAtLeast(0L)
        controller.seekTo(clamped)
        updateSubtitleCue(clamped)
        _playerState.value = _playerState.value.copy(positionMs = clamped)
    }

    fun stepQueue(delta: Int) {
        val controller = _controllerFlow.value ?: return
        persistCurrentPosition(force = true)
        if (delta < 0 && controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
        } else if (delta > 0 && controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val controller = _controllerFlow.value ?: return
        if (index !in _playerState.value.queue.indices) return
        persistCurrentPosition(force = true)
        controller.seekToDefaultPosition(index)
        controller.play()
    }

    fun setPlaybackSpeed(speed: Float) {
        val controller = _controllerFlow.value ?: return
        controller.setPlaybackSpeed(speed)
        _playerState.value = _playerState.value.copy(speed = speed)
    }

    fun setAspectRatioMode(mode: AspectRatioMode) {
        _playerState.value = _playerState.value.copy(aspectRatioMode = mode)
    }

    fun toggleShuffle() {
        val controller = _controllerFlow.value ?: return
        val next = !controller.shuffleModeEnabled
        controller.shuffleModeEnabled = next
        _playerState.value = _playerState.value.copy(shuffleEnabled = next)
    }

    fun cycleRepeatMode() {
        val controller = _controllerFlow.value ?: return
        val nextMode = when (_playerState.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        controller.repeatMode = when (nextMode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
        _playerState.value = _playerState.value.copy(repeatMode = nextMode)
    }

    fun selectAudioTrack(option: MediaTrackOption) {
        val controller = _controllerFlow.value ?: return
        val group = controller.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        val params = controller.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
        controller.trackSelectionParameters = params
    }

    fun selectEmbeddedSubtitleTrack(option: MediaTrackOption) {
        val controller = _controllerFlow.value ?: return
        val group = controller.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        val params = controller.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
        controller.trackSelectionParameters = params
        _playerState.value = _playerState.value.copy(
            externalSubtitles = emptyList(),
            externalSubtitleName = null,
            subtitleOffsetMs = 0L,
            activeSubtitleText = null
        )
    }

    fun disableSubtitles() {
        val controller = _controllerFlow.value
        if (controller != null) {
            controller.trackSelectionParameters = controller.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
        }
        _playerState.value = _playerState.value.copy(
            externalSubtitles = emptyList(),
            externalSubtitleName = null,
            subtitleOffsetMs = 0L,
            activeSubtitleText = null
        )
    }

    fun adjustSubtitleSync(deltaMs: Long) {
        val nextOffset = (_playerState.value.subtitleOffsetMs + deltaMs).coerceIn(-30_000L, 30_000L)
        _playerState.value = _playerState.value.copy(subtitleOffsetMs = nextOffset)
        updateSubtitleCue(_playerState.value.positionMs)
    }

    fun resetSubtitleSync() {
        _playerState.value = _playerState.value.copy(subtitleOffsetMs = 0L)
        updateSubtitleCue(_playerState.value.positionMs)
    }

    fun loadExternalSubtitleUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = ByteArray(SubtitleParser.MAX_SUBTITLE_BYTES + 1)
                        var total = 0
                        while (total < bytes.size) {
                            val read = stream.read(bytes, total, bytes.size - total)
                            if (read <= 0) break
                            total += read
                        }
                        if (total > SubtitleParser.MAX_SUBTITLE_BYTES) {
                            throw IllegalStateException("Subtitle file is larger than 5 MB.")
                        }
                        String(bytes, 0, total, Charsets.UTF_8)
                    } ?: throw IllegalStateException("Cannot read subtitle file.")
                }
                val cues = SubtitleParser.parseSubtitleCues(text)
                if (cues.isEmpty()) {
                    throw IllegalStateException("No valid subtitle cues were found in that file.")
                }
                _controllerFlow.value?.let { controller ->
                    controller.trackSelectionParameters = controller.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                }
                val currentPos = _playerState.value.positionMs
                val activeCue = SubtitleParser.subtitleCueAt(cues, currentPos, 0L)?.text
                _playerState.value = _playerState.value.copy(
                    externalSubtitles = cues,
                    externalSubtitleName = uri.lastPathSegment?.substringAfterLast('/') ?: "External subtitles",
                    subtitleOffsetMs = 0L,
                    activeSubtitleText = activeCue
                )
                _toastMessage.value = "Subtitles loaded (${cues.size} cues)"
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "Could not load subtitles."
            }
        }
    }

    fun retryCurrentPlayback() {
        val queue = _playerState.value.queue
        val idx = _playerState.value.currentIndex
        if (queue.isNotEmpty()) {
            openPlayer(queue, idx)
        }
    }

    fun skipAfterError() {
        val queue = _playerState.value.queue
        val nextIdx = _playerState.value.currentIndex + 1
        if (nextIdx in queue.indices) {
            openPlayer(queue, nextIdx)
        }
    }

    private fun extractTrackOptions(tracks: Tracks) {
        val audioList = mutableListOf<MediaTrackOption>()
        val textList = mutableListOf<MediaTrackOption>()
        tracks.groups.forEachIndexed { groupIdx, group ->
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (trackIdx in 0 until group.length) {
                    val format = group.getTrackFormat(trackIdx)
                    val lang = format.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }
                        ?.let { Locale.forLanguageTag(it).displayLanguage.takeIf { d -> d.isNotBlank() } ?: it }
                    val label = format.label?.takeIf { it.isNotBlank() }
                        ?: lang
                        ?: "Audio Track ${audioList.size + 1}"
                    val detailParts = buildList {
                        if (lang != null && lang != label) add(lang)
                        if (format.channelCount > 0) add("${format.channelCount}ch")
                        if (format.sampleRate > 0) add("${format.sampleRate / 1000} kHz")
                    }
                    audioList.add(
                        MediaTrackOption(
                            groupIndex = groupIdx,
                            trackIndex = trackIdx,
                            label = label,
                            detail = detailParts.joinToString(" · "),
                            isSelected = group.isTrackSelected(trackIdx),
                            isSupported = group.isTrackSupported(trackIdx)
                        )
                    )
                }
            } else if (group.type == C.TRACK_TYPE_TEXT) {
                for (trackIdx in 0 until group.length) {
                    val format = group.getTrackFormat(trackIdx)
                    val lang = format.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }
                        ?.let { Locale.forLanguageTag(it).displayLanguage.takeIf { d -> d.isNotBlank() } ?: it }
                    val label = format.label?.takeIf { it.isNotBlank() }
                        ?: lang
                        ?: "Subtitle ${textList.size + 1}"
                    textList.add(
                        MediaTrackOption(
                            groupIndex = groupIdx,
                            trackIndex = trackIdx,
                            label = label,
                            detail = lang ?: "",
                            isSelected = group.isTrackSelected(trackIdx),
                            isSupported = group.isTrackSupported(trackIdx)
                        )
                    )
                }
            }
        }
        _playerState.value = _playerState.value.copy(
            audioTracks = audioList,
            subtitleTracks = textList
        )
    }

    private fun startPositionTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                val controller = _controllerFlow.value
                if (controller != null && _playerState.value.isOpen) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                        ?: _playerState.value.durationMs
                    updateSubtitleCue(pos)
                    _playerState.value = _playerState.value.copy(
                        positionMs = pos,
                        durationMs = dur,
                        isPlaying = controller.isPlaying
                    )
                    val now = System.currentTimeMillis()
                    if (controller.isPlaying && now - lastPersistedPositionTick >= 5000L) {
                        lastPersistedPositionTick = now
                        persistCurrentPosition(force = false)
                    }
                }
                delay(250L)
            }
        }
    }

    private fun updateSubtitleCue(posMs: Long) {
        val state = _playerState.value
        val cues = state.externalSubtitles
        if (cues.isNotEmpty()) {
            val cue = SubtitleParser.subtitleCueAt(cues, posMs, state.subtitleOffsetMs)?.text
            if (cue != state.activeSubtitleText) {
                _playerState.value = state.copy(activeSubtitleText = cue)
            }
        }
    }

    fun persistCurrentPosition(force: Boolean = true) {
        val controller = _controllerFlow.value ?: return
        val item = _playerState.value.currentItem ?: return
        val pos = controller.currentPosition.coerceAtLeast(0L)
        viewModelScope.launch {
            repository.saveResumePosition(item.id, pos, force = force)
        }
    }

    override fun onCleared() {
        persistCurrentPosition(force = true)
        tickerJob?.cancel()
        activeImportJob?.cancel()
        activeDeviceScanJob?.cancel()
        repository.deviceScanner.stopWatching()
        _controllerFlow.value?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
