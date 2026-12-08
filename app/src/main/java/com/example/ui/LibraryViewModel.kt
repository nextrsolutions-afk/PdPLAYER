package com.example.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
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
import com.example.data.DocumentHelper
import com.example.data.LibraryRepository
import com.example.data.LibraryState
import com.example.data.PlaybackGestures
import com.example.data.SubtitleCue
import com.example.data.SubtitleParser
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.ImportSummary
import com.example.model.MediaItem
import com.example.model.ROOT_FOLDER_ID
import com.example.model.RepeatMode
import com.example.model.ThemeMode
import com.example.model.ViewerCapability
import com.example.player.PlaybackService
import com.google.common.util.concurrent.ListenableFuture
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
    val audioTracks: List<MediaTrackOption> = emptyList(),
    val subtitleTracks: List<MediaTrackOption> = emptyList(),
    val externalSubtitles: List<SubtitleCue> = emptyList(),
    val externalSubtitleName: String? = null,
    val activeSubtitleText: String? = null,
    val videoAspectRatio: Float = 16f / 9f,
    val errorMessage: String? = null
) {
    val currentItem: MediaItem?
        get() = queue.getOrNull(currentIndex)
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    val repository = LibraryRepository(application)
    val libraryState: StateFlow<LibraryState> = repository.state

    private val _playerState = MutableStateFlow(PlayerUiState())
    val playerState: StateFlow<PlayerUiState> = _playerState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    val fileTools = FileToolsDelegate(
        application = application,
        repository = repository,
        scope = viewModelScope,
        showToast = { msg -> _toastMessage.value = msg }
    )

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val _controllerFlow = MutableStateFlow<MediaController?>(null)
    val controllerFlow: StateFlow<MediaController?> = _controllerFlow.asStateFlow()

    private var tickerJob: Job? = null
    private var lastPersistedPositionTick = 0L
    private var pendingResumeSeekMs: Long? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playerState.value = _playerState.value.copy(isPlaying = isPlaying)
            if (!isPlaying) {
                persistCurrentPosition()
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
            if (newIndex in queue.indices) {
                val active = queue[newIndex]
                val resume = PlaybackGestures.resumePositionForMedia(active.resumeMs, active.durationMs)
                pendingResumeSeekMs = resume
                _playerState.value = _playerState.value.copy(
                    currentIndex = newIndex,
                    durationMs = active.durationMs,
                    positionMs = resume ?: 0L,
                    externalSubtitles = emptyList(),
                    externalSubtitleName = null,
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
                errorMessage = "This file could not be played on this device.\n${error.localizedMessage ?: error.errorCodeName}"
            )
        }
    }

    init {
        viewModelScope.launch {
            repository.initialize()
        }
        connectMediaController()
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
            }
        }, ContextCompat.getMainExecutor(context))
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

    fun importFiles(uris: List<Uri>, folderId: String = ROOT_FOLDER_ID) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _importing.value = true
            try {
                val summary = repository.importUris(uris, folderId)
                notifyImportSummary(summary)
            } catch (e: Exception) {
                _toastMessage.value = "Could not import files: ${e.message ?: "Unknown error"}"
            } finally {
                _importing.value = false
            }
        }
    }

    fun importFolderCopy(treeUri: Uri, folderId: String = ROOT_FOLDER_ID) {
        viewModelScope.launch {
            _importing.value = true
            try {
                val summary = repository.importDocumentTree(treeUri, folderId)
                notifyImportSummary(summary)
            } catch (e: Exception) {
                _toastMessage.value = "Could not import folder: ${e.message ?: "Unknown error"}"
            } finally {
                _importing.value = false
            }
        }
    }

    fun linkExternalFolder(treeUri: Uri) {
        viewModelScope.launch {
            _importing.value = true
            try {
                val summary = repository.linkExternalFolder(treeUri)
                if (summary.importedCount > 0) {
                    _toastMessage.value = "Linked ${summary.importedCount} files from external folder."
                } else if (summary.issues.isNotEmpty()) {
                    _toastMessage.value = summary.issues.first().message
                } else {
                    _toastMessage.value = "Folder linked and up to date."
                }
            } catch (e: Exception) {
                _toastMessage.value = "Could not link folder: ${e.message ?: "Unknown error"}"
            } finally {
                _importing.value = false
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
            "No files were added."
        } else {
            parts.joinToString(" · ") + "."
        }
    }

    fun openFileEntry(entry: FileEntry, queueContext: List<FileEntry> = emptyList()) {
        val uri = repository.resolveFileUri(entry)
        if (uri == null) {
            _toastMessage.value = if (entry.isLinkedExternal) {
                "Permission to this external file was revoked or it was moved."
            } else {
                "This file is no longer available in local storage."
            }
            return
        }

        viewModelScope.launch { repository.recordOpened(entry.id, entry.durationMs) }

        val typeInfo = FileTypeRegistry.classify(entry.name, entry.mimeType)
        when (typeInfo.viewerCapability) {
            ViewerCapability.IN_APP_MEDIA -> {
                val mediaQueue = queueContext.mapNotNull { it.toMediaItemOrNull() }
                    .ifEmpty { listOfNotNull(entry.toMediaItemOrNull()) }
                val idx = mediaQueue.indexOfFirst { it.id == entry.id }.coerceAtLeast(0)
                if (mediaQueue.isNotEmpty()) {
                    openPlayer(mediaQueue, idx)
                }
            }
            ViewerCapability.IN_APP_PDF -> {
                fileTools.openViewer(ActiveFileViewer.Pdf(entry, uri))
            }
            ViewerCapability.IN_APP_TEXT -> {
                fileTools.openViewer(ActiveFileViewer.Text(entry, uri, isRtf = typeInfo.extension == "rtf"))
            }
            ViewerCapability.IN_APP_IMAGE -> {
                fileTools.openViewer(ActiveFileViewer.Image(entry, uri))
            }
            ViewerCapability.IN_APP_ARCHIVE -> {
                fileTools.openViewer(ActiveFileViewer.Archive(entry, uri, entry.name))
            }
            ViewerCapability.IN_APP_APK_INFO -> {
                viewModelScope.launch {
                    val info = withContext(Dispatchers.IO) {
                        val file = repository.resolveLocalFile(entry)
                        if (file != null) DocumentHelper.inspectApk(getApplication(), file, entry.name) else null
                    }
                    fileTools.openViewer(ActiveFileViewer.Apk(entry, info))
                }
            }
            ViewerCapability.EXTERNAL_ONLY -> {
                fileTools.openViewer(ActiveFileViewer.ExternalFallback(entry, uri))
            }
        }
    }

    fun toggleFavorite(id: String) {
        viewModelScope.launch { repository.toggleFavorite(id) }
    }

    fun createFolder(name: String, parentId: String) {
        runLibraryAction { repository.createFolder(name, parentId) }
    }

    fun createTextFile(name: String, content: String, folderId: String) {
        runLibraryAction {
            val created = repository.createTextFile(name, content, folderId)
            _toastMessage.value = "Created ${created.name}"
        }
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

    fun copyItems(ids: Set<String>, targetFolderId: String) {
        runLibraryAction {
            val count = repository.copyItems(ids, targetFolderId)
            _toastMessage.value = "Copied $count ${if (count == 1) "file" else "files"}."
        }
    }

    fun deleteItems(ids: Set<String>) {
        runLibraryAction {
            repository.deleteItems(ids)
            fileTools.removeDeletedIdsFromScanResults(ids)
        }
    }

    fun restoreFromRecycleBin(recycleIds: Set<String>) {
        runLibraryAction {
            val restored = repository.restoreFromRecycleBin(recycleIds)
            _toastMessage.value = "Restored $restored ${if (restored == 1) "file" else "files"}."
        }
    }

    fun permanentlyDeleteFromRecycleBin(recycleIds: Set<String>) {
        runLibraryAction {
            repository.permanentlyDeleteFromRecycleBin(recycleIds)
            _toastMessage.value = "Permanently deleted."
        }
    }

    fun emptyRecycleBin() {
        runLibraryAction {
            repository.emptyRecycleBin()
            _toastMessage.value = "Recycle Bin emptied."
        }
    }

    fun exportEntriesToSaf(entryIds: Set<String>, targetTreeUri: Uri) {
        runLibraryAction {
            val count = repository.exportEntriesToSafDirectory(entryIds, targetTreeUri)
            _toastMessage.value = "Exported $count ${if (count == 1) "file" else "files"} to selected folder."
        }
    }

    fun updatePdfReadingState(fileId: String, lastPage: Int, bookmarks: List<Int>) {
        viewModelScope.launch {
            repository.updatePdfReadingState(fileId, lastPage, bookmarks)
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

        val resolvedMediaItems = mutableListOf<Media3Item>()
        val validQueue = mutableListOf<MediaItem>()
        var adjustedStartIndex = 0

        for ((idx, item) in queue.withIndex()) {
            val uri = repository.resolvePlayableUri(item)
            if (uri != null) {
                if (idx == safeIndex) adjustedStartIndex = validQueue.size
                validQueue.add(item)
                resolvedMediaItems.add(
                    Media3Item.Builder()
                        .setMediaId(item.id)
                        .setUri(uri)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(item.name)
                                .setAlbumTitle("PD PLAYER")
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
        val resumeAt = PlaybackGestures.resumePositionForMedia(startItem.resumeMs, startItem.durationMs)
        pendingResumeSeekMs = resumeAt

        controller.setMediaItems(resolvedMediaItems, adjustedStartIndex, resumeAt ?: 0L)
        controller.setPlaybackSpeed(_playerState.value.speed)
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
            activeSubtitleText = null,
            errorMessage = null
        )

        viewModelScope.launch {
            repository.recordOpened(startItem.id, startItem.durationMs)
        }
        startPositionTicker()
    }

    fun closePlayer(stopPlayback: Boolean = true) {
        persistCurrentPosition()
        tickerJob?.cancel()
        tickerJob = null
        if (stopPlayback) {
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
        persistCurrentPosition()
        if (delta < 0 && controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
        } else if (delta > 0 && controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val controller = _controllerFlow.value ?: return
        if (index !in _playerState.value.queue.indices) return
        persistCurrentPosition()
        controller.seekToDefaultPosition(index)
        controller.play()
    }

    fun setPlaybackSpeed(speed: Float) {
        val controller = _controllerFlow.value ?: return
        controller.setPlaybackSpeed(speed)
        _playerState.value = _playerState.value.copy(speed = speed)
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
            activeSubtitleText = null
        )
    }

    fun loadExternalSubtitleUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw IllegalStateException("Cannot read subtitle file.")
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
                val activeCue = SubtitleParser.subtitleCueAt(cues, currentPos)?.text
                _playerState.value = _playerState.value.copy(
                    externalSubtitles = cues,
                    externalSubtitleName = uri.lastPathSegment?.substringAfterLast('/') ?: "External subtitles",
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
                        persistCurrentPosition()
                    }
                }
                delay(250L)
            }
        }
    }

    private fun updateSubtitleCue(posMs: Long) {
        val cues = _playerState.value.externalSubtitles
        if (cues.isNotEmpty()) {
            val cue = SubtitleParser.subtitleCueAt(cues, posMs)?.text
            if (cue != _playerState.value.activeSubtitleText) {
                _playerState.value = _playerState.value.copy(activeSubtitleText = cue)
            }
        }
    }

    fun persistCurrentPosition() {
        val controller = _controllerFlow.value ?: return
        val item = _playerState.value.currentItem ?: return
        val pos = controller.currentPosition.coerceAtLeast(0L)
        viewModelScope.launch {
            repository.saveResumePosition(item.id, pos)
        }
    }

    override fun onCleared() {
        persistCurrentPosition()
        tickerJob?.cancel()
        _controllerFlow.value?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
