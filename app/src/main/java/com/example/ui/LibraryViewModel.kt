package com.example.ui

import android.app.Application
import android.content.ComponentName
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.text.CueGroup
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.DevicePermissionHelper
import com.example.data.DocumentHelper
import com.example.data.InstalledAppsRepository
import com.example.data.LibraryRepository
import com.example.data.LibraryState
import com.example.data.PlaybackGestures
import com.example.data.StoragePermissionStatus
import com.example.data.SubtitleCue
import com.example.data.SubtitleParser
import com.example.model.AspectRatioMode
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.ImportSummary
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.ROOT_FOLDER_ID
import com.example.model.RepeatMode
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import com.example.model.ViewerCapability
import com.example.player.PlaybackErrorMapper
import com.example.player.PlaybackService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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
    val audioSessionId: Int = 0,
    val sleepTimerEndAtMs: Long? = null,
    val abLoopStartMs: Long? = null,
    val abLoopEndMs: Long? = null,
    val errorMessage: String? = null
) {
    val currentItem: MediaItem?
        get() = queue.getOrNull(currentIndex)
}

@UnstableApi
class LibraryViewModel internal constructor(
    application: Application,
    autoConnectMediaController: Boolean
) : AndroidViewModel(application) {

    constructor(application: Application) : this(application, true)

    private val repository = LibraryRepository(application)
    val libraryState: StateFlow<LibraryState> = repository.state
    val installedAppsRepo: InstalledAppsRepository = repository.installedAppsRepo
    val permissionHelper: DevicePermissionHelper = repository.permissionHelper

    private val _playerState = MutableStateFlow(PlayerUiState())
    val playerState: StateFlow<PlayerUiState> = _playerState.asStateFlow()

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

    private val allowServiceConnection: Boolean = autoConnectMediaController
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val _controllerFlow = MutableStateFlow<MediaController?>(null)
    val controllerFlow: StateFlow<MediaController?> = _controllerFlow.asStateFlow()

    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playbackRequestToken = 0L
    private var tickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var activeImportJob: Job? = null
    private var deviceScanJob: Job? = null
    private var observerDebounceJob: Job? = null
    private var mediaObserver: ContentObserver? = null
    private var lastScanCompletedAtMs: Long = 0L
    private var lastPersistedPositionTick = 0L
    private var lastAbLoopSeekAtMs = 0L
    private var pendingResumeSeekMs: Long? = null
    private var pendingPlayRequest: Pair<List<MediaItem>, Int>? = null

    private val playerListener = object : Player.Listener {
        @androidx.media3.common.util.UnstableApi
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            _playerState.value = _playerState.value.copy(audioSessionId = audioSessionId)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playerState.value = _playerState.value.copy(isPlaying = isPlaying)
            if (isPlaying) {
                if (tickerJob?.isActive != true) {
                    startPositionTicker()
                }
            } else {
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
                    abLoopStartMs = null,
                    abLoopEndMs = null,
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
            val current = repository.state.value
            val prefs = current.preferences
            _playerState.value = _playerState.value.copy(speed = prefs.defaultSpeed)
            if (prefs.autoSyncLinkedFolders && current.linkedFolders.isNotEmpty()) {
                repository.syncLinkedFolders()
            }
            if (current.storagePermissionStatus == StoragePermissionStatus.GRANTED) {
                refreshDeviceStorage(forceRefresh = false)
            }
        }
        registerMediaStoreObserver()
    }

    private fun registerMediaStoreObserver() {
        try {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    if (libraryState.value.storagePermissionStatus != StoragePermissionStatus.GRANTED) return
                    observerDebounceJob?.cancel()
                    observerDebounceJob = viewModelScope.launch {
                        delay(1_100L)
                        if (libraryState.value.storagePermissionStatus == StoragePermissionStatus.GRANTED) {
                            // A MediaStore change may arrive while an earlier scan is running.
                            // Force a fresh pass so the deletion/change is not silently skipped.
                            refreshDeviceStorage(forceRefresh = true)
                        }
                    }
                }
            }
            getApplication<Application>().contentResolver.registerContentObserver(
                MediaStore.Files.getContentUri("external"),
                true,
                observer
            )
            mediaObserver = observer
        } catch (_: Exception) {
        }
    }

    fun onAppResumed() {
        viewModelScope.launch {
            val previous = libraryState.value.storagePermissionStatus
            val current = repository.refreshStoragePermissionStatus()
            if (current == StoragePermissionStatus.GRANTED) {
                val stale = (System.currentTimeMillis() - lastScanCompletedAtMs) > 15_000L
                if (previous != StoragePermissionStatus.GRANTED || stale) {
                    refreshDeviceStorage(forceRefresh = false)
                }
                if (fileTools.deviceBrowser.value.isOpen) {
                    fileTools.refreshCurrentDeviceDirectory()
                }
            } else if (previous == StoragePermissionStatus.GRANTED) {
                deviceScanJob?.cancel()
                if (fileTools.deviceBrowser.value.isOpen) {
                    fileTools.refreshCurrentDeviceDirectory()
                }
            }
        }
    }

    fun refreshDeviceStorage(forceRefresh: Boolean = false) {
        if (deviceScanJob?.isActive == true && !forceRefresh) return
        deviceScanJob?.cancel()
        deviceScanJob = viewModelScope.launch {
            val output = repository.scanDeviceStorage(forceRefresh = forceRefresh)
            if (output != null) {
                lastScanCompletedAtMs = output.completedAt
                if (fileTools.storageOverview.value != null) {
                    fileTools.refreshStorageOverview()
                }
            }
        }
    }

    fun cancelDeviceScan() {
        deviceScanJob?.cancel()
        deviceScanJob = null
    }

    fun dismissStoragePromptBanner() {
        repository.dismissStoragePromptBanner()
    }

    private fun connectMediaController() {
        if (!allowServiceConnection) return
        if (_controllerFlow.value != null || controllerFuture != null) return
        val context = getApplication<Application>()
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val controller = future.get()
                controller.addListener(playerListener)
                _controllerFlow.value = controller
                val pending = pendingPlayRequest
                pendingPlayRequest = null
                if (pending != null && _playerState.value.isOpen) {
                    startPlaybackWithController(controller, pending.first, pending.second)
                }
            } catch (_: Exception) {
                controllerFuture = null
                val hadPending = pendingPlayRequest != null
                pendingPlayRequest = null
                if (hadPending || _playerState.value.isOpen) {
                    _playerState.value = _playerState.value.copy(
                        isLoading = false,
                        errorMessage = "Playback service unavailable."
                    )
                }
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
        viewModelScope.launch { repository.updatePreferences(transform) }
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
            _toastMessage.value = "Playback history and saved resume positions cleared."
        }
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
        viewModelScope.launch { repository.toggleFavorite(id) }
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
        runLibraryAction { repository.renameItem(id, name) }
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
            val result = repository.deleteItems(ids)
            fileTools.removeDeletedIdsFromScanResults(result.removedIds)
            val messages = buildList {
                if (result.removedIds.isNotEmpty()) {
                    add("Removed ${result.removedIds.size} ${if (result.removedIds.size == 1) "item" else "items"}.")
                }
                if (result.recycleFailures.isNotEmpty()) {
                    add("Could not move to Recycle Bin; kept in library: ${result.recycleFailures.joinToString()}.")
                }
                if (result.deviceDeleteErrors.isNotEmpty()) {
                    add(result.deviceDeleteErrors.first())
                }
            }
            _toastMessage.value = messages.joinToString(" ").ifBlank { "No files were removed." }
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
            repository.deletePermanentlyFromRecycleBin(recycleIds)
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
            repository.updatePdfReadingState(fileId, page, bookmarks)
        }
    }

    suspend fun computeFileSha256(fileId: String): String? {
        return repository.computeAndCacheSha256(fileId)
    }

    fun openFileEntry(entry: FileEntry) {
        val typeInfo = FileTypeRegistry.classify(entry.name, entry.mimeType)
        val normalizedMediaCategory = when (typeInfo.category) {
            com.example.model.FileCategory.VIDEO,
            com.example.model.FileCategory.AUDIO -> typeInfo.category
            else -> null
        }
        // Some providers report a generic/OTHER category even when the MIME type
        // identifies playable audio or video. Normalize that metadata before
        // building the MediaItem so these files still open in the built-in player.
        val playableEntry = if (entry.mediaKindOrNull == null && normalizedMediaCategory != null) {
            entry.copy(category = normalizedMediaCategory)
        } else {
            entry
        }
        val kind = playableEntry.mediaKindOrNull
        if (kind != null) {
            val folderQueue = if (playableEntry.isDeviceFile) {
                val parentPath = playableEntry.deviceFilePath?.let { File(it).parent }
                if (parentPath != null) {
                    libraryState.value.discoveredFiles
                        .filter { candidate ->
                            candidate.mediaKindOrNull == kind &&
                                candidate.deviceFilePath?.let { File(it).parent == parentPath } == true
                        }
                        .sortedBy { it.name.lowercase(Locale.ROOT) }
                        .mapNotNull { it.toMediaItemOrNull() }
                } else {
                    emptyList()
                }
            } else {
                libraryState.value.itemsFor(folderId = playableEntry.folderId)
                    .filter { it.kind == kind }
            }
            val queue = if (folderQueue.any { it.id == playableEntry.id }) {
                folderQueue
            } else {
                playableEntry.toMediaItemOrNull()?.let(::listOf) ?: emptyList()
            }
            val idx = queue.indexOfFirst { it.id == playableEntry.id }
            if (idx >= 0) {
                openPlayer(queue, idx)
                return
            }
            playableEntry.toMediaItemOrNull()?.let { openPlayer(listOf(it), 0) }
            if (playableEntry.toMediaItemOrNull() == null) {
                showToast("This media file could not be prepared for playback.")
            }
            return
        }

        when (typeInfo.viewerCapability) {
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
            ViewerCapability.IN_APP_MEDIA -> {
                showToast("This audio or video file could not be identified for the built-in player.")
            }
            else -> {
                viewModelScope.launch {
                    val uri = withContext(Dispatchers.IO) { repository.resolveFileUri(entry) }
                    when (typeInfo.viewerCapability) {
                        ViewerCapability.IN_APP_PDF -> {
                            if (uri == null) {
                                showToast("This PDF file is no longer accessible.")
                            } else {
                                repository.recordOpened(entry.id)
                                fileTools.openViewer(ActiveFileViewer.Pdf(entry, uri))
                            }
                        }
                        ViewerCapability.IN_APP_IMAGE -> {
                            if (uri == null) {
                                showToast("This image file is no longer accessible.")
                            } else {
                                repository.recordOpened(entry.id)
                                fileTools.openViewer(ActiveFileViewer.Image(entry, uri))
                            }
                        }
                        ViewerCapability.IN_APP_TEXT -> {
                            if (uri == null) {
                                showToast("This document is no longer accessible.")
                            } else {
                                repository.recordOpened(entry.id)
                                fileTools.openViewer(
                                    ActiveFileViewer.Text(entry, uri, isRtf = typeInfo.extension == "rtf")
                                )
                            }
                        }
                        ViewerCapability.IN_APP_ARCHIVE -> {
                            if (uri == null) {
                                showToast("This archive is no longer accessible.")
                            } else {
                                repository.recordOpened(entry.id)
                                fileTools.openViewer(ActiveFileViewer.Archive(entry, uri, entry.name))
                            }
                        }
                        ViewerCapability.EXTERNAL_ONLY -> {
                            fileTools.openViewer(ActiveFileViewer.ExternalFallback(entry, uri))
                        }
                        ViewerCapability.IN_APP_APK_INFO,
                        ViewerCapability.IN_APP_MEDIA -> Unit
                    }
                }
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
        playbackRequestToken++
        val controller = _controllerFlow.value
        if (controller == null) {
            val startItem = queue[safeIndex]
            _playerState.value = _playerState.value.copy(
                isOpen = true,
                queue = queue,
                currentIndex = safeIndex,
                isLoading = allowServiceConnection,
                positionMs = 0L,
                durationMs = startItem.durationMs,
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                externalSubtitles = emptyList(),
                externalSubtitleName = null,
                subtitleOffsetMs = 0L,
                activeSubtitleText = null,
                errorMessage = null
            )
            if (allowServiceConnection) {
                pendingPlayRequest = queue to safeIndex
                connectMediaController()
            }
            return
        }
        startPlaybackWithController(controller, queue, safeIndex)
    }

    private fun startPlaybackWithController(
        controller: MediaController,
        queue: List<MediaItem>,
        safeIndex: Int
    ) {
        val requestToken = ++playbackRequestToken
        val prefs = libraryState.value.preferences
        val requestedStart = queue[safeIndex]

        _playerState.value = _playerState.value.copy(
            isOpen = true,
            queue = queue,
            currentIndex = safeIndex,
            isLoading = true,
            positionMs = 0L,
            durationMs = requestedStart.durationMs,
            audioTracks = emptyList(),
            subtitleTracks = emptyList(),
            externalSubtitles = emptyList(),
            externalSubtitleName = null,
            subtitleOffsetMs = 0L,
            activeSubtitleText = null,
            errorMessage = null
        )

        viewModelScope.launch {
            val resolution = withContext(Dispatchers.IO) {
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
                Triple(resolvedMediaItems, validQueue, adjustedStartIndex)
            }

            if (requestToken != playbackRequestToken) return@launch
            val (resolvedMediaItems, validQueue, adjustedStartIndex) = resolution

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
                return@launch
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

            repository.recordOpened(startItem.id, startItem.durationMs)
            startPositionTicker()
        }
    }

    fun closePlayer(stopPlayback: Boolean = true) {
        pendingPlayRequest = null
        playbackRequestToken++
        persistCurrentPosition(force = true)
        val forceStop = stopPlayback || !libraryState.value.preferences.backgroundAudioEnabled
        if (forceStop) {
            tickerJob?.cancel()
            tickerJob = null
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

    fun setSleepTimer(minutes: Int) {
        if (minutes !in 1..240) return
        sleepTimerJob?.cancel()
        val endAt = System.currentTimeMillis() + minutes * 60_000L
        _playerState.value = _playerState.value.copy(sleepTimerEndAtMs = endAt)
        sleepTimerJob = viewModelScope.launch {
            delay(minutes * 60_000L)
            if (_playerState.value.sleepTimerEndAtMs == endAt) {
                _controllerFlow.value?.pause()
                _playerState.value = _playerState.value.copy(sleepTimerEndAtMs = null)
                _toastMessage.value = "Sleep timer finished. Playback paused."
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _playerState.value = _playerState.value.copy(sleepTimerEndAtMs = null)
        _toastMessage.value = "Sleep timer cancelled."
    }

    fun toggleAbLoopPoint() {
        val controller = _controllerFlow.value ?: return
        val position = controller.currentPosition.coerceAtLeast(0L)
        val current = _playerState.value
        when {
            current.abLoopStartMs == null || current.abLoopEndMs != null -> {
                lastAbLoopSeekAtMs = 0L
                _playerState.value = current.copy(abLoopStartMs = position, abLoopEndMs = null)
                _toastMessage.value = "A point set at " + com.example.model.formatDuration(position) + ". Set B point later."
            }
            position > current.abLoopStartMs -> {
                _playerState.value = current.copy(abLoopEndMs = position)
                _toastMessage.value = "A-B loop enabled."
            }
            else -> _toastMessage.value = "Set B after the A point."
        }
    }

    fun clearAbLoop() {
        lastAbLoopSeekAtMs = 0L
        _playerState.value = _playerState.value.copy(abLoopStartMs = null, abLoopEndMs = null)
        _toastMessage.value = "A-B loop cleared."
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
                        DocumentHelper.decodeBytes(bytes.copyOf(total)).first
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
                val playerUi = _playerState.value
                if (controller != null && (playerUi.isOpen || controller.isPlaying)) {
                    var pos = controller.currentPosition.coerceAtLeast(0L)
                    val loopStart = playerUi.abLoopStartMs
                    val loopEnd = playerUi.abLoopEndMs
                    val now = System.currentTimeMillis()
                    if (
                        controller.isPlaying &&
                        loopStart != null &&
                        loopEnd != null &&
                        pos >= loopEnd &&
                        now - lastAbLoopSeekAtMs >= 750L
                    ) {
                        // Avoid issuing another seek every 250 ms while ExoPlayer
                        // is still applying the previous A-point seek.
                        controller.seekTo(loopStart)
                        lastAbLoopSeekAtMs = now
                        pos = loopStart
                    }
                    val dur = controller.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                        ?: playerUi.durationMs
                    if (playerUi.isOpen) {
                        updateSubtitleCue(pos)
                    }
                    _playerState.value = _playerState.value.copy(
                        positionMs = pos,
                        durationMs = dur,
                        isPlaying = controller.isPlaying
                    )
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

    fun toggleCurrentPlaybackBookmark() {
        val controller = _controllerFlow.value ?: return
        val item = _playerState.value.currentItem ?: return
        val position = controller.currentPosition.coerceAtLeast(0L)
        val wasSaved = item.playbackBookmarksMs.any { (it - position) in -1_500L..1_500L }
        viewModelScope.launch {
            val bookmarks = repository.togglePlaybackBookmark(item.id, position)
            val current = _playerState.value
            val updatedQueue = current.queue.map { queued ->
                if (queued.id == item.id) queued.copy(playbackBookmarksMs = bookmarks) else queued
            }
            _playerState.value = current.copy(queue = updatedQueue)
            _toastMessage.value = if (wasSaved) {
                "Playback bookmark removed."
            } else {
                "Playback bookmark saved at " + com.example.model.formatDuration(position) + "."
            }
        }
    }

    fun persistCurrentPosition(force: Boolean = true) {
        val controller = _controllerFlow.value ?: return
        val item = _playerState.value.currentItem ?: return
        val pos = controller.currentPosition.coerceAtLeast(0L)
        persistScope.launch {
            repository.saveResumePosition(item.id, pos, force = force)
        }
    }

    override fun onCleared() {
        val controller = _controllerFlow.value
        val item = _playerState.value.currentItem
        val finalPos = controller?.currentPosition?.coerceAtLeast(0L)
        tickerJob?.cancel()
        activeImportJob?.cancel()
        deviceScanJob?.cancel()
        observerDebounceJob?.cancel()
        mediaObserver?.let { obs ->
            try {
                getApplication<Application>().contentResolver.unregisterContentObserver(obs)
            } catch (_: Exception) {
            }
        }
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        if (item != null && finalPos != null) {
            persistScope.launch {
                try {
                    repository.saveResumePosition(item.id, finalPos, force = true)
                } finally {
                    persistScope.cancel()
                }
            }
        } else {
            persistScope.cancel()
        }
    }
}
