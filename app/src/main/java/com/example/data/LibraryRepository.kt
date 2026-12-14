package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.model.ArchiveConflictStrategy
import com.example.model.ArchiveProgress
import com.example.model.CachedFileHash
import com.example.model.DeviceFileUserState
import com.example.model.DeviceScanProgress
import com.example.model.DuplicateScanHistoryEntry
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileLayoutMode
import com.example.model.FileTypeRegistry
import com.example.model.ImportIssue
import com.example.model.ImportSummary
import com.example.model.LibraryFolder
import com.example.model.LinkedFolder
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.MediaSort
import com.example.model.PersistedLibraryPayload
import com.example.model.PersistedLibraryPayloadV2
import com.example.model.ROOT_FOLDER_ID
import com.example.model.RecycleBinEntry
import com.example.model.SafDocumentNode
import com.example.model.SavedPlaylist
import com.example.model.ScannedFileCandidate
import com.example.model.SubtitlePosition
import com.example.model.SubtitleSize
import com.example.model.SubtitleStyle
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class DeleteItemsResult(
    val removedIds: Set<String> = emptySet(),
    val recycleFailures: List<String> = emptyList(),
    val deviceDeleteErrors: List<String> = emptyList()
)

data class RecycleBinDeleteResult(
    val deletedCount: Int = 0,
    val failedNames: List<String> = emptyList()
)

data class LibraryState(
    val ready: Boolean = false,
    val items: List<MediaItem> = emptyList(),
    val folders: List<LibraryFolder> = listOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library")),
    val playlists: List<SavedPlaylist> = emptyList(),
    val linkedFolders: List<LinkedFolder> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.DARK,
    val preferences: UserPreferences = UserPreferences(),
    val cacheBytes: Long = 0L,
    val files: List<FileEntry> = items.map { FileEntry.fromMediaItem(it) },
    val recycleBin: List<RecycleBinEntry> = emptyList(),
    val hashCache: Map<String, CachedFileHash> = emptyMap(),
    val duplicateHistory: List<DuplicateScanHistoryEntry> = emptyList(),
    val discoveredFiles: List<FileEntry> = emptyList(),
    val storagePermissionStatus: StoragePermissionStatus = StoragePermissionStatus.DENIED,
    val storageBannerDismissed: Boolean = false,
    val deviceScanProgress: DeviceScanProgress = DeviceScanProgress(),
    val deviceFileStates: Map<String, DeviceFileUserState> = emptyMap()
) {
    val allAccessibleFiles: List<FileEntry> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (discoveredFiles.isEmpty()) files else files + discoveredFiles
    }

    val allMediaItems: List<MediaItem> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (discoveredFiles.isEmpty()) {
            items
        } else {
            items + discoveredFiles.mapNotNull { it.toMediaItemOrNull() }
        }
    }

    val totalStorageBytes: Long
        get() = files.filter { !it.isLinkedExternal }.sumOf { it.sizeBytes }

    val totalDisplayBytes: Long
        get() = allAccessibleFiles.sumOf { it.sizeBytes }

    val totalDiscoveredBytes: Long
        get() = discoveredFiles.sumOf { it.sizeBytes }

    val recentlyPlayed: List<MediaItem>
        get() = itemsFor(recentOnly = true)

    val recentlyAdded: List<MediaItem>
        get() = allMediaItems.sortedByDescending { it.addedAt }

    val recentlyAddedFiles: List<FileEntry>
        get() = allAccessibleFiles.sortedByDescending { it.modifiedAt.takeIf { m -> m > 0L } ?: it.addedAt }

    val favorites: List<MediaItem>
        get() = itemsFor(favoritesOnly = true)

    fun childFolders(parentId: String): List<LibraryFolder> {
        return folders
            .filter { it.parentId == parentId }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    fun folderPath(id: String): List<LibraryFolder> {
        val byId = folders.associateBy { it.id }
        var current = byId[id] ?: return emptyList()
        val path = mutableListOf<LibraryFolder>()
        val visited = HashSet<String>()
        while (visited.add(current.id)) {
            path.add(current)
            if (current.id == ROOT_FOLDER_ID) break
            current = byId[current.parentId ?: ROOT_FOLDER_ID] ?: break
        }
        if (path.isEmpty() || path.last().id != ROOT_FOLDER_ID) {
            return byId[ROOT_FOLDER_ID]?.let { listOf(it) } ?: emptyList()
        }
        return path.reversed()
    }

    fun itemsFor(
        kind: MediaKind? = null,
        folderId: String? = null,
        favoritesOnly: Boolean = false,
        recentOnly: Boolean = false,
        includeDiscovered: Boolean = true
    ): List<MediaItem> {
        val source = if (includeDiscovered && folderId == null) allMediaItems else items
        val filtered = source.filter { item ->
            if (kind != null && item.kind != kind) return@filter false
            if (folderId != null && item.folderId != folderId) return@filter false
            if (favoritesOnly && !item.favorite) return@filter false
            if (recentOnly && item.lastPlayedAt == null) return@filter false
            true
        }
        return if (recentOnly) {
            filtered.sortedByDescending { it.lastPlayedAt ?: 0L }
        } else {
            filtered.sortedBy { it.name.lowercase(Locale.ROOT) }
        }
    }

    fun filesFor(
        category: FileCategory? = null,
        folderId: String? = null,
        favoritesOnly: Boolean = false,
        recentOnly: Boolean = false,
        includeDiscovered: Boolean = true
    ): List<FileEntry> {
        val source = if (includeDiscovered && folderId == null) allAccessibleFiles else files
        val filtered = source.filter { entry ->
            if (category != null && entry.category != category) return@filter false
            if (folderId != null && entry.folderId != folderId) return@filter false
            if (favoritesOnly && !entry.favorite) return@filter false
            if (recentOnly && entry.lastOpenedAt == null) return@filter false
            true
        }
        return if (recentOnly) {
            filtered.sortedByDescending { it.lastOpenedAt ?: 0L }
        } else {
            filtered.sortedBy { it.name.lowercase(Locale.ROOT) }
        }
    }
}

class LibraryRepository(
    private val context: Context,
    val permissionHelper: DevicePermissionHelper = DevicePermissionHelper(context),
    val storage: MediaStorage = MediaStorage(context),
    val deviceScanner: DeviceStorageScanner = DeviceStorageScanner(context, storage)
) {

    val thumbnailCache = MediaThumbnailCache(context)
    val thumbnailLoader = ThumbnailLoader(context)
    val storageAnalyzer = StorageAnalyzer(context)
    val duplicateDetector = DuplicateDetector(storage)
    val installedAppsRepo = InstalledAppsRepository(context)
    val archiveManager = ArchiveManager(context)

    private val sourceProviders: List<MediaSourceProvider> = listOf(
        LocalMediaSourceProvider(storage),
        DeviceMediaSourceProvider(storage),
        SafMediaSourceProvider(storage)
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val metadataFileV1: File
        get() = File(context.filesDir, LIBRARY_FILE_NAME_V1)
    private val metadataFileV2: File
        get() = File(context.filesDir, LIBRARY_FILE_NAME_V2)

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    fun resolvePlayableUri(item: MediaItem): Uri? {
        val provider = sourceProviders.firstOrNull { it.owns(item) }
        return provider?.resolveUri(item) ?: storage.uriForItem(item)
    }

    fun resolveFileUri(entry: FileEntry): Uri? = storage.resolveFileUri(entry)

    fun resolveLocalFile(entry: FileEntry): File? = storage.resolveLocalFile(entry)

    suspend fun initialize() {
        mutex.withLock {
            if (_state.value.ready) return
            val loaded = withContext(Dispatchers.IO) {
                storage.cleanupTempFiles()
                loadInternal()
            }
            _state.value = loaded.copy(ready = true)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        mutex.withLock {
            prefs.edit().putString(THEME_KEY, mode.name).apply()
            _state.value = _state.value.copy(themeMode = mode)
        }
    }

    suspend fun updatePreferences(transform: (UserPreferences) -> UserPreferences) {
        mutex.withLock {
            val updatedPrefs = transform(_state.value.preferences)
            saveUserPreferences(updatedPrefs)
            _state.value = _state.value.copy(preferences = updatedPrefs)
        }
    }

    suspend fun refreshCacheStats() = withContext(Dispatchers.IO) {
        val bytes = cacheTotalBytes()
        mutex.withLock {
            _state.value = _state.value.copy(cacheBytes = bytes)
        }
    }

    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        thumbnailLoader.clear()
        val reclaimed = thumbnailCache.clearAll() + storage.cleanupTempFiles()
        val remaining = cacheTotalBytes()
        mutex.withLock {
            _state.value = _state.value.copy(cacheBytes = remaining)
        }
        reclaimed
    }

    suspend fun refreshStoragePermissionStatus(): StoragePermissionStatus {
        val status = permissionHelper.currentStatus()
        val dismissed = permissionHelper.isPromptDismissed()
        mutex.withLock {
            val current = _state.value
            val clearedDiscovered = if (status != StoragePermissionStatus.GRANTED) {
                deviceScanner.clearIndexCache()
                emptyList()
            } else {
                current.discoveredFiles
            }
            _state.value = current.copy(
                storagePermissionStatus = status,
                storageBannerDismissed = if (status == StoragePermissionStatus.GRANTED) false else dismissed,
                discoveredFiles = clearedDiscovered,
                deviceScanProgress = if (status != StoragePermissionStatus.GRANTED) {
                    DeviceScanProgress()
                } else {
                    current.deviceScanProgress
                }
            )
        }
        return status
    }

    fun dismissStoragePromptBanner() {
        permissionHelper.dismissPromptForSessionOrUser()
        _state.update { it.copy(storageBannerDismissed = true) }
    }

    suspend fun scanDeviceStorage(forceRefresh: Boolean = false): DeviceScanOutput? {
        val status = refreshStoragePermissionStatus()
        if (status != StoragePermissionStatus.GRANTED) return null

        return try {
            val userStates = mutex.withLock { _state.value.deviceFileStates }
            if (!forceRefresh && _state.value.discoveredFiles.isEmpty()) {
                val cached = withContext(Dispatchers.IO) {
                    deviceScanner.loadCachedIndexEntries(userStates)
                }
                if (cached.isNotEmpty()) {
                    mutex.withLock {
                        _state.update { it.copy(discoveredFiles = cached) }
                    }
                }
            }
            val output = deviceScanner.scanAllAccessible(
                userStates = userStates,
                onProgress = { prog ->
                    _state.update { it.copy(deviceScanProgress = prog) }
                }
            )
            mutex.withLock {
                val latestStates = _state.value.deviceFileStates
                val projected = output.entries.map { entry ->
                    val path = entry.deviceFilePath ?: return@map entry
                    val st = latestStates[path] ?: return@map entry
                    entry.copy(
                        favorite = st.favorite,
                        lastOpenedAt = st.lastOpenedAt,
                        resumeMs = st.resumeMs,
                        playbackBookmarksMs = st.playbackBookmarksMs,
                        durationMs = if (st.durationMs > 0L) st.durationMs else entry.durationMs,
                        lastPdfPage = st.lastPdfPage,
                        pdfBookmarks = st.pdfBookmarks,
                        contentHash = st.contentHash
                    )
                }
                val finalProgress = DeviceScanProgress(
                    isScanning = false,
                    scannedDirectories = output.scannedDirectories,
                    discoveredFilesCount = projected.size,
                    skippedRestrictedCount = output.skippedRestrictedCount,
                    unreadableFilesCount = output.unreadableFilesCount,
                    isIncremental = output.isIncremental,
                    lastCompletedAt = output.completedAt
                )
                _state.update {
                    it.copy(
                        discoveredFiles = projected,
                        deviceScanProgress = finalProgress
                    )
                }
            }
            output
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    deviceScanProgress = it.deviceScanProgress.copy(
                        isScanning = false,
                        errorMessage = e.message ?: "Scan failed."
                    )
                )
            }
            null
        }
    }

    suspend fun clearPlaybackHistory() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val clearedFiles = current.files.map { entry ->
                entry.copy(lastOpenedAt = null, resumeMs = 0L)
            }
            val clearedDeviceStates = current.deviceFileStates.mapValues { (_, st) ->
                st.copy(lastOpenedAt = null, resumeMs = 0L)
            }
            val clearedDiscovered = current.discoveredFiles.map { entry ->
                entry.copy(lastOpenedAt = null, resumeMs = 0L)
            }
            val updated = syncItemsFromFiles(
                current.copy(
                    files = clearedFiles,
                    discoveredFiles = clearedDiscovered,
                    deviceFileStates = clearedDeviceStates
                )
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun importUris(
        uris: List<Uri>,
        folderId: String = ROOT_FOLDER_ID,
        skipDuplicates: Boolean = _state.value.preferences.skipDuplicatesOnImport
    ): ImportSummary = withContext(Dispatchers.IO) {
        val current = mutex.withLock { _state.value }
        val targetFolderId = if (current.folders.any { it.id == folderId }) folderId else ROOT_FOLDER_ID
        val existingHashes = current.files.mapNotNull { it.contentHash }.toMutableSet()
        val existingNames = current.files.map { it.name.lowercase(Locale.ROOT) to it.sizeBytes }.toMutableSet()
        val workingFolderNames = current.files
            .filter { it.folderId == targetFolderId }
            .map { it.name }
            .toMutableList()
        val newEntries = mutableListOf<FileEntry>()
        val issues = mutableListOf<ImportIssue>()
        var skippedDuplicates = 0
        var cancelled = false

        try {
            for (uri in uris) {
                currentCoroutineContext().ensureActive()
                val (rawName, sizeHint) = storage.queryDisplayNameAndSize(uri)
                val typeInfo = FileTypeRegistry.classify(rawName)
                if (skipDuplicates && sizeHint > 0L && (rawName.lowercase(Locale.ROOT) to sizeHint) in existingNames) {
                    skippedDuplicates++
                    continue
                }
                val ext = typeInfo.extension.ifBlank { "bin" }
                val id = newId("file")
                val storedName = "$id.$ext"
                val isMedia = typeInfo.category == FileCategory.VIDEO || typeInfo.category == FileCategory.AUDIO
                try {
                    val result = storage.saveEntryFromUri(
                        uri = uri,
                        storedName = storedName,
                        extractMediaMeta = isMedia,
                        targetDir = storage.libraryDir
                    )
                    if (skipDuplicates && result.contentHash in existingHashes) {
                        storage.deleteEntryFile(storedName)
                        skippedDuplicates++
                        continue
                    }
                    existingHashes.add(result.contentHash)
                    existingNames.add(rawName.lowercase(Locale.ROOT) to result.sizeBytes)

                    val uniqueName = availableFileName(rawName, workingFolderNames)
                    workingFolderNames.add(uniqueName)

                    val now = System.currentTimeMillis()
                    val modifiedAt = storage.queryLastModified(uri)
                    val resolvedMime = result.metadata.mimeType ?: typeInfo.mimeType
                    newEntries.add(
                        FileEntry(
                            id = id,
                            name = uniqueName,
                            storedName = storedName,
                            category = typeInfo.category,
                            mimeType = resolvedMime,
                            sizeBytes = result.sizeBytes,
                            durationMs = result.metadata.durationMs,
                            folderId = targetFolderId,
                            favorite = false,
                            resumeMs = 0L,
                            addedAt = now,
                            createdAt = modifiedAt,
                            modifiedAt = modifiedAt,
                            contentHash = result.contentHash,
                            title = result.metadata.title,
                            artist = result.metadata.artist,
                            album = result.metadata.album,
                            videoWidth = result.metadata.videoWidth,
                            videoHeight = result.metadata.videoHeight
                        )
                    )
                } catch (ce: CancellationException) {
                    storage.deleteEntryFile(storedName)
                    throw ce
                } catch (e: Exception) {
                    storage.deleteEntryFile(storedName)
                    issues.add(ImportIssue(rawName, e.message ?: "Could not import this file."))
                }
            }
        } catch (_: CancellationException) {
            cancelled = true
        }

        if (newEntries.isNotEmpty()) {
            mutex.withLock {
                val latest = _state.value
                val resolvedFolder = if (latest.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
                val existingDestNames = latest.files
                    .filter { it.folderId == resolvedFolder }
                    .map { it.name }
                    .toMutableList()
                val merged = newEntries.map { entry ->
                    val unique = availableFileName(entry.name, existingDestNames)
                    existingDestNames.add(unique)
                    entry.copy(folderId = resolvedFolder, name = unique)
                }
                val newCacheEntries = merged.mapNotNull { entry ->
                    val h = entry.contentHash ?: return@mapNotNull null
                    entry.id to CachedFileHash(entry.sizeBytes, entry.modifiedAt, h)
                }.toMap()
                val updated = syncItemsFromFiles(
                    latest.copy(
                        files = latest.files + merged,
                        hashCache = latest.hashCache + newCacheEntries
                    )
                )
                savePayload(updated)
                _state.value = updated
            }
        }

        ImportSummary(
            importedCount = newEntries.size,
            skippedDuplicates = skippedDuplicates,
            issues = issues,
            cancelled = cancelled
        )
    }

    suspend fun importDocumentTree(
        treeUri: Uri,
        folderId: String = ROOT_FOLDER_ID
    ): ImportSummary = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext ImportSummary(0, 0, listOf(ImportIssue("Folder", "Could not open selected folder.")))
        val collectedUris = mutableListOf<Uri>()
        val issues = mutableListOf<ImportIssue>()
        try {
            collectTreeUris(rootDoc, depth = 0, counter = intArrayOf(0), out = collectedUris)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            issues.add(ImportIssue(rootDoc.name ?: "Folder", e.message ?: "Folder traversal failed."))
        }
        if (collectedUris.isEmpty()) {
            return@withContext ImportSummary(0, 0, issues)
        }
        val summary = importUris(collectedUris, folderId = folderId)
        summary.copy(issues = issues + summary.issues)
    }

    suspend fun linkExternalFolder(treeUri: Uri): ImportSummary = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
        }

        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext ImportSummary(0, 0, listOf(ImportIssue("Folder", "Could not access selected folder.")))
        val folderName = rootDoc.name?.takeIf { it.isNotBlank() } ?: "External folder"
        val treeUriString = treeUri.toString()

        val scannedDocs = mutableListOf<DocumentFile>()
        val issues = mutableListOf<ImportIssue>()
        try {
            collectTreeDocs(rootDoc, depth = 0, counter = intArrayOf(0), out = scannedDocs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            issues.add(ImportIssue(folderName, e.message ?: "Could not scan folder."))
        }

        val currentSnapshot = mutex.withLock { _state.value }
        val existingUris = currentSnapshot.files.mapNotNull { it.externalUri }.toHashSet()
        val existingLinked = currentSnapshot.linkedFolders.find { it.uri == treeUriString }
        val targetFolderId = existingLinked?.folderId ?: newId("folder")
        val addedEntries = mutableListOf<FileEntry>()
        val now = System.currentTimeMillis()

        for (doc in scannedDocs) {
            currentCoroutineContext().ensureActive()
            val docUriStr = doc.uri.toString()
            if (docUriStr in existingUris) continue
            val docName = doc.name ?: continue
            val typeInfo = FileTypeRegistry.classify(docName, doc.type)
            val isMedia = typeInfo.category == FileCategory.VIDEO || typeInfo.category == FileCategory.AUDIO
            val metadata = if (isMedia) storage.extractMetadata(doc.uri) else ExtractedMediaMetadata()
            val modifiedAt = doc.lastModified().takeIf { it > 0L } ?: now
            addedEntries.add(
                FileEntry(
                    id = newId("ext"),
                    name = docName,
                    storedName = "",
                    category = typeInfo.category,
                    mimeType = metadata.mimeType ?: typeInfo.mimeType,
                    sizeBytes = doc.length().coerceAtLeast(0L),
                    durationMs = metadata.durationMs,
                    folderId = targetFolderId,
                    favorite = false,
                    resumeMs = 0L,
                    addedAt = now,
                    createdAt = modifiedAt,
                    modifiedAt = modifiedAt,
                    externalUri = docUriStr,
                    sourceTreeUri = treeUriString,
                    title = metadata.title,
                    artist = metadata.artist,
                    album = metadata.album,
                    videoWidth = metadata.videoWidth,
                    videoHeight = metadata.videoHeight
                )
            )
            existingUris.add(docUriStr)
        }

        mutex.withLock {
            var current = _state.value
            val latestLinked = current.linkedFolders.find { it.uri == treeUriString }
            val resolvedFolderId = latestLinked?.folderId ?: run {
                val candidateName = availableFolderName(folderName, ROOT_FOLDER_ID, "", current.folders)
                val newFolder = LibraryFolder(
                    id = targetFolderId,
                    name = candidateName,
                    parentId = ROOT_FOLDER_ID
                )
                current = current.copy(folders = current.folders + newFolder)
                newFolder.id
            }

            val finalAdded = addedEntries.map { it.copy(folderId = resolvedFolderId) }
            val syncTime = System.currentTimeMillis()
            val updatedLinked = if (latestLinked != null) {
                current.linkedFolders.map {
                    if (it.uri == treeUriString) it.copy(lastSyncedAt = syncTime, permissionLost = false) else it
                }
            } else {
                current.linkedFolders + LinkedFolder(
                    uri = treeUriString,
                    displayName = folderName,
                    folderId = resolvedFolderId,
                    addedAt = syncTime,
                    lastSyncedAt = syncTime,
                    permissionLost = false
                )
            }

            val updated = syncItemsFromFiles(
                current.copy(
                    files = current.files + finalAdded,
                    linkedFolders = updatedLinked
                )
            )
            savePayload(updated)
            _state.value = updated
            ImportSummary(
                importedCount = finalAdded.size,
                skippedDuplicates = (scannedDocs.size - finalAdded.size).coerceAtLeast(0),
                issues = issues
            )
        }
    }

    suspend fun syncLinkedFolders() = withContext(Dispatchers.IO) {
        val linkedList = _state.value.linkedFolders
        for (linked in linkedList) {
            currentCoroutineContext().ensureActive()
            val treeUri = Uri.parse(linked.uri)
            val doc = DocumentFile.fromTreeUri(context, treeUri)
            val canRead = doc != null && doc.exists() && doc.canRead()
            if (!canRead) {
                mutex.withLock {
                    val cur = _state.value
                    val updated = cur.copy(
                        linkedFolders = cur.linkedFolders.map {
                            if (it.uri == linked.uri) it.copy(permissionLost = true) else it
                        }
                    )
                    savePayload(updated)
                    _state.value = updated
                }
                continue
            }
            linkExternalFolder(treeUri)
        }
    }

    suspend fun unlinkExternalFolder(uriString: String) = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
        }
        mutex.withLock {
            val current = _state.value
            val removedIds = current.files.filter { it.sourceTreeUri == uriString }.map { it.id }.toSet()
            removedIds.forEach { thumbnailCache.invalidate(it) }
            val updated = syncItemsFromFiles(
                current.copy(
                    files = current.files.filterNot { it.sourceTreeUri == uriString },
                    linkedFolders = current.linkedFolders.filterNot { it.uri == uriString },
                    playlists = current.playlists.map { pl ->
                        pl.copy(itemIds = pl.itemIds.filterNot { it in removedIds })
                    },
                    hashCache = current.hashCache.filterKeys { it !in removedIds },
                    cacheBytes = cacheTotalBytes()
                )
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun createTextFile(
        fileName: String,
        content: String,
        folderId: String = ROOT_FOLDER_ID
    ): FileEntry = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val trimmed = fileName.trim()
            if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..")) {
                throw IllegalArgumentException("Enter a valid file name.")
            }
            val resolvedName = if (trimmed.contains('.')) trimmed else "$trimmed.txt"
            val targetFolderId = if (current.folders.any { it.id == folderId }) folderId else ROOT_FOLDER_ID
            if (current.files.any { it.folderId == targetFolderId && it.name.equals(resolvedName, ignoreCase = true) }) {
                throw IllegalArgumentException("A file named “$resolvedName” already exists in this folder.")
            }
            val typeInfo = FileTypeRegistry.classify(resolvedName)
            val id = newId("file")
            val ext = typeInfo.extension.ifBlank { "txt" }
            val storedName = "$id.$ext"
            val stored = storage.saveBytesToLibrary(content.toByteArray(StandardCharsets.UTF_8), storedName)
            val now = System.currentTimeMillis()
            val entry = FileEntry(
                id = id,
                name = resolvedName,
                storedName = storedName,
                category = typeInfo.category,
                mimeType = typeInfo.mimeType,
                sizeBytes = stored.sizeBytes,
                folderId = targetFolderId,
                addedAt = now,
                createdAt = now,
                modifiedAt = now,
                contentHash = stored.contentHash
            )
            val updated = syncItemsFromFiles(
                current.copy(
                    files = current.files + entry,
                    hashCache = current.hashCache + (id to CachedFileHash(stored.sizeBytes, now, stored.contentHash))
                )
            )
            savePayload(updated)
            _state.value = updated
            entry
        }
    }

    suspend fun toggleFavorite(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val devTarget = current.discoveredFiles.find { it.id == id }
            if (devTarget != null && devTarget.deviceFilePath != null) {
                val path = devTarget.deviceFilePath
                val prev = current.deviceFileStates[path] ?: DeviceFileUserState()
                val nextFav = !prev.favorite
                val nextStates = current.deviceFileStates + (path to prev.copy(favorite = nextFav))
                val updatedDiscovered = current.discoveredFiles.map {
                    if (it.id == id) it.copy(favorite = nextFav) else it
                }
                val updated = current.copy(discoveredFiles = updatedDiscovered, deviceFileStates = nextStates)
                savePayload(updated)
                _state.value = updated
                return@withLock
            }
            val updatedFiles = current.files.map {
                if (it.id == id) it.copy(favorite = !it.favorite) else it
            }
            val updated = syncItemsFromFiles(current.copy(files = updatedFiles))
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun recordOpened(id: String, durationMs: Long = 0L) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val now = System.currentTimeMillis()
            val devTarget = current.discoveredFiles.find { it.id == id }
            if (devTarget != null && devTarget.deviceFilePath != null) {
                val path = devTarget.deviceFilePath
                val prev = current.deviceFileStates[path] ?: DeviceFileUserState()
                val nextDur = if (durationMs > 0L) durationMs else prev.durationMs
                val nextStates = current.deviceFileStates + (path to prev.copy(lastOpenedAt = now, durationMs = nextDur))
                val updatedDiscovered = current.discoveredFiles.map {
                    if (it.id == id) it.copy(lastOpenedAt = now, durationMs = if (durationMs > 0L) durationMs else it.durationMs) else it
                }
                val updated = current.copy(discoveredFiles = updatedDiscovered, deviceFileStates = nextStates)
                savePayload(updated)
                _state.value = updated
                return@withLock
            }
            val updatedFiles = current.files.map {
                if (it.id == id) {
                    it.copy(
                        lastOpenedAt = now,
                        durationMs = if (durationMs > 0L) durationMs else it.durationMs
                    )
                } else {
                    it
                }
            }
            val updated = syncItemsFromFiles(current.copy(files = updatedFiles))
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun saveResumePosition(
        id: String,
        positionMs: Long,
        force: Boolean = false
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val clamped = positionMs.coerceAtLeast(0L)
            val devTarget = current.discoveredFiles.find { it.id == id }
            if (devTarget != null && devTarget.deviceFilePath != null) {
                if (devTarget.resumeMs == clamped) return@withContext
                if (!force && clamped > 0L && abs(devTarget.resumeMs - clamped) < 1000L) return@withContext
                val path = devTarget.deviceFilePath
                val prev = current.deviceFileStates[path] ?: DeviceFileUserState()
                val nextStates = current.deviceFileStates + (path to prev.copy(resumeMs = clamped))
                val updatedDiscovered = current.discoveredFiles.map {
                    if (it.id == id) it.copy(resumeMs = clamped) else it
                }
                val updated = current.copy(discoveredFiles = updatedDiscovered, deviceFileStates = nextStates)
                savePayload(updated)
                _state.value = updated
                return@withContext
            }
            val existing = current.files.find { it.id == id } ?: return@withContext
            if (existing.resumeMs == clamped) return@withContext
            if (!force && clamped > 0L && abs(existing.resumeMs - clamped) < 1000L) return@withContext
            val updatedFiles = current.files.map {
                if (it.id == id) it.copy(resumeMs = clamped) else it
            }
            val updated = syncItemsFromFiles(current.copy(files = updatedFiles))
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun togglePlaybackBookmark(id: String, positionMs: Long): List<Long> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val position = positionMs.coerceAtLeast(0L)
            val deviceTarget = current.discoveredFiles.find { it.id == id && it.deviceFilePath != null }
            val fileTarget = current.files.find { it.id == id }

            val existing = deviceTarget?.playbackBookmarksMs
                ?: fileTarget?.playbackBookmarksMs
                ?: return@withLock emptyList()

            val matching = existing.firstOrNull { abs(it - position) <= 1_500L }
            val updatedBookmarks = if (matching != null) {
                existing.filterNot { it == matching }
            } else {
                (existing + position).distinct().sorted()
            }

            val updated = if (deviceTarget != null) {
                val path = deviceTarget.deviceFilePath ?: return@withLock existing
                val previous = current.deviceFileStates[path] ?: DeviceFileUserState()
                val nextStates = current.deviceFileStates + (
                    path to previous.copy(playbackBookmarksMs = updatedBookmarks)
                )
                current.copy(
                    discoveredFiles = current.discoveredFiles.map {
                        if (it.id == id) it.copy(playbackBookmarksMs = updatedBookmarks) else it
                    },
                    deviceFileStates = nextStates
                )
            } else {
                syncItemsFromFiles(
                    current.copy(
                        files = current.files.map {
                            if (it.id == id) it.copy(playbackBookmarksMs = updatedBookmarks) else it
                        }
                    )
                )
            }
            savePayload(updated)
            _state.value = updated
            updatedBookmarks
        }
    }

    suspend fun updatePdfReadingState(
        fileId: String,
        page: Int,
        bookmarks: List<Int>
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val normalizedPage = page.coerceAtLeast(0)
            val normalizedBookmarks = bookmarks.distinct().sorted()
            val devTarget = current.discoveredFiles.find { it.id == fileId }
            if (devTarget != null && devTarget.deviceFilePath != null) {
                if (devTarget.lastPdfPage == normalizedPage && devTarget.pdfBookmarks == normalizedBookmarks) {
                    return@withContext
                }
                val path = devTarget.deviceFilePath
                val prev = current.deviceFileStates[path] ?: DeviceFileUserState()
                val nextStates = current.deviceFileStates + (
                    path to prev.copy(lastPdfPage = normalizedPage, pdfBookmarks = normalizedBookmarks)
                )
                val updatedDiscovered = current.discoveredFiles.map {
                    if (it.id == fileId) it.copy(lastPdfPage = normalizedPage, pdfBookmarks = normalizedBookmarks) else it
                }
                val updated = current.copy(discoveredFiles = updatedDiscovered, deviceFileStates = nextStates)
                savePayload(updated)
                _state.value = updated
                return@withContext
            }
            val existing = current.files.find { it.id == fileId } ?: return@withContext
            if (existing.lastPdfPage == normalizedPage && existing.pdfBookmarks == normalizedBookmarks) {
                return@withContext
            }
            val updated = syncItemsFromFiles(
                current.copy(
                    files = current.files.map {
                        if (it.id == fileId) {
                            it.copy(lastPdfPage = normalizedPage, pdfBookmarks = normalizedBookmarks)
                        } else {
                            it
                        }
                    }
                )
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun computeAndCacheSha256(fileId: String): String? = withContext(Dispatchers.IO) {
        val entry = mutex.withLock {
            val s = _state.value
            s.files.find { it.id == fileId } ?: s.discoveredFiles.find { it.id == fileId }
        } ?: return@withContext null
        val hash = storage.resolveLocalFile(entry)?.let { storage.computeSha256ForFile(it) }
            ?: storage.resolveFileUri(entry)?.let { storage.computeSha256ForUri(it) }
            ?: return@withContext null
        mutex.withLock {
            val current = _state.value
            if (entry.isDeviceFile && entry.deviceFilePath != null) {
                val path = entry.deviceFilePath
                val prev = current.deviceFileStates[path] ?: DeviceFileUserState()
                val nextStates = current.deviceFileStates + (path to prev.copy(contentHash = hash))
                val updatedDiscovered = current.discoveredFiles.map {
                    if (it.id == fileId) it.copy(contentHash = hash) else it
                }
                val updated = current.copy(discoveredFiles = updatedDiscovered, deviceFileStates = nextStates)
                savePayload(updated)
                _state.value = updated
            } else {
                val updated = syncItemsFromFiles(
                    current.copy(
                        files = current.files.map {
                            if (it.id == fileId) it.copy(contentHash = hash) else it
                        },
                        hashCache = current.hashCache + (
                            fileId to CachedFileHash(entry.sizeBytes, entry.modifiedAt, hash)
                        )
                    )
                )
                savePayload(updated)
                _state.value = updated
            }
        }
        hash
    }

    suspend fun renameItem(id: String, newName: String) = withContext(Dispatchers.IO) {
        val devEntry = mutex.withLock {
            _state.value.discoveredFiles.find { it.id == id }
        }
        if (devEntry != null && devEntry.deviceFilePath != null) {
            val oldPath = devEntry.deviceFilePath
            val renamedFile = deviceScanner.renameFileOrDir(File(oldPath), newName)
            val newCanonical = renamedFile.canonicalPath
            deviceScanner.replacePathInIndex(oldPath, renamedFile)
            mutex.withLock {
                val current = _state.value
                val oldState = current.deviceFileStates[oldPath]
                val nextStates = if (oldState != null) {
                    (current.deviceFileStates - oldPath) + (newCanonical to oldState)
                } else {
                    current.deviceFileStates
                }
                val info = FileTypeRegistry.classify(renamedFile.name)
                val newRec = com.example.model.DiscoveredFileRecord(
                    canonicalPath = newCanonical,
                    name = renamedFile.name,
                    sizeBytes = renamedFile.length().coerceAtLeast(0L),
                    modifiedAt = renamedFile.lastModified().coerceAtLeast(0L),
                    category = info.category,
                    mimeType = info.mimeType,
                    isInDownloads = devEntry.isInDownloads
                )
                val replacement = deviceScanner.recordToEntry(newRec, nextStates[newCanonical])
                val updatedDiscovered = current.discoveredFiles.map {
                    if (it.id == id) replacement else it
                }
                val updated = current.copy(
                    discoveredFiles = updatedDiscovered,
                    deviceFileStates = nextStates
                )
                savePayload(updated)
                _state.value = updated
            }
            return@withContext
        }

        mutex.withLock {
            val current = _state.value
            val target = current.files.find { it.id == id } ?: return@withContext
            val trimmed = newName.trim()
            if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..")) {
                throw IllegalArgumentException("Enter a valid file name.")
            }
            val ext = target.name.substringAfterLast('.', "")
            val resolvedName = if (ext.isNotEmpty() && !trimmed.lowercase(Locale.ROOT).endsWith(".${ext.lowercase(Locale.ROOT)}")) {
                "$trimmed.$ext"
            } else {
                trimmed
            }
            if (current.files.any {
                    it.id != id &&
                        it.folderId == target.folderId &&
                        it.name.equals(resolvedName, ignoreCase = true)
                }
            ) {
                throw IllegalArgumentException("A file with that name already exists in this folder.")
            }
            val now = System.currentTimeMillis()
            val updated = syncItemsFromFiles(
                current.copy(
                    files = current.files.map {
                        if (it.id == id) it.copy(name = resolvedName, modifiedAt = now) else it
                    }
                )
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun createFolder(name: String, parentId: String = ROOT_FOLDER_ID) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val trimmed = name.trim()
            if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
                throw IllegalArgumentException("Enter a valid folder name.")
            }
            if (current.folders.none { it.id == parentId }) {
                throw IllegalArgumentException("Choose a folder that still exists.")
            }
            if (current.folders.any { it.parentId == parentId && it.name.equals(trimmed, ignoreCase = true) }) {
                throw IllegalArgumentException("A folder with that name already exists.")
            }
            val folder = LibraryFolder(
                id = newId("folder"),
                name = trimmed,
                parentId = parentId
            )
            val updated = current.copy(folders = current.folders + folder)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun renameFolder(id: String, newName: String) = withContext(Dispatchers.IO) {
        if (id == ROOT_FOLDER_ID) throw IllegalArgumentException("The Library folder cannot be renamed.")
        mutex.withLock {
            val current = _state.value
            val target = current.folders.find { it.id == id } ?: return@withContext
            val trimmed = newName.trim()
            if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
                throw IllegalArgumentException("Enter a valid folder name.")
            }
            if (current.folders.any {
                    it.id != id && it.parentId == target.parentId && it.name.equals(trimmed, ignoreCase = true)
                }
            ) {
                throw IllegalArgumentException("A folder with that name already exists.")
            }
            val updated = current.copy(
                folders = current.folders.map { if (it.id == id) it.copy(name = trimmed) else it }
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun deleteFolder(id: String) = withContext(Dispatchers.IO) {
        if (id == ROOT_FOLDER_ID) return@withContext
        mutex.withLock {
            val current = _state.value
            val folder = current.folders.find { it.id == id } ?: return@withContext
            val parentId = folder.parentId?.takeIf { pid -> current.folders.any { it.id == pid } } ?: ROOT_FOLDER_ID
            val remaining = current.folders.filterNot { it.id == id }.toMutableList()
            for (i in remaining.indices) {
                if (remaining[i].parentId == id) {
                    val resolved = availableFolderName(
                        remaining[i].name,
                        parentId,
                        remaining[i].id,
                        remaining
                    )
                    remaining[i] = remaining[i].copy(name = resolved, parentId = parentId)
                }
            }
            val occupied = current.files
                .filter { it.folderId == parentId }
                .map { it.name }
                .toMutableList()
            val updatedFiles = current.files.map { entry ->
                if (entry.folderId == id) {
                    val safeName = availableFileName(entry.name, occupied)
                    occupied.add(safeName)
                    entry.copy(folderId = parentId, name = safeName)
                } else {
                    entry
                }
            }
            val updated = syncItemsFromFiles(current.copy(folders = remaining, files = updatedFiles))
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun moveItems(ids: Set<String>, folderId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            if (current.folders.none { it.id == folderId }) {
                throw IllegalArgumentException("Choose a folder that still exists.")
            }
            val occupiedInDest = current.files
                .filter { it.folderId == folderId && it.id !in ids }
                .map { it.name }
                .toMutableList()
            val updatedFiles = current.files.map { entry ->
                if (entry.id in ids && entry.folderId != folderId) {
                    val safeName = availableFileName(entry.name, occupiedInDest)
                    occupiedInDest.add(safeName)
                    entry.copy(folderId = folderId, name = safeName)
                } else {
                    entry
                }
            }
            val updated = syncItemsFromFiles(current.copy(files = updatedFiles))
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun copyItems(ids: Set<String>, folderId: String): Int = withContext(Dispatchers.IO) {
        val (librarySources, deviceSources, initialOccupied) = mutex.withLock {
            val current = _state.value
            if (current.folders.none { it.id == folderId }) {
                throw IllegalArgumentException("Choose a folder that still exists.")
            }
            val lib = current.files.filter { it.id in ids }
            val dev = current.discoveredFiles.filter { it.id in ids }
            val occ = current.files.filter { it.folderId == folderId }.map { it.name }.toMutableList()
            Triple(lib, dev, occ)
        }

        val copies = mutableListOf<FileEntry>()
        val now = System.currentTimeMillis()
        try {
            for (source in librarySources) {
                currentCoroutineContext().ensureActive()
                if (source.isLinkedExternal) {
                    throw IllegalStateException("External folder links cannot be copied directly. Import a local copy instead.")
                }
                val newId = newId("copy")
                val ext = source.storedName.substringAfterLast('.', FileTypeRegistry.extensionOf(source.name).ifBlank { "bin" })
                val newStored = "$newId.$ext"
                val size = storage.copyEntryFile(source.storedName, newStored)
                val safeName = availableFileName(source.name, initialOccupied)
                initialOccupied.add(safeName)
                copies.add(
                    source.copy(
                        id = newId,
                        name = safeName,
                        storedName = newStored,
                        sizeBytes = size,
                        folderId = folderId,
                        favorite = false,
                        resumeMs = 0L,
                        lastOpenedAt = null,
                        addedAt = now,
                        createdAt = now,
                        modifiedAt = now
                    )
                )
            }
            for (source in deviceSources) {
                currentCoroutineContext().ensureActive()
                val srcFile = source.deviceFilePath?.let(::File) ?: continue
                if (!srcFile.exists() || !srcFile.canRead()) continue
                val newId = newId("copy")
                val ext = FileTypeRegistry.extensionOf(source.name).ifBlank { "bin" }
                val newStored = "$newId.$ext"
                val saved = storage.saveEntryFromUri(
                    uri = Uri.fromFile(srcFile),
                    storedName = newStored,
                    extractMediaMeta = source.mediaKindOrNull != null,
                    targetDir = storage.libraryDir
                )
                val safeName = availableFileName(source.name, initialOccupied)
                initialOccupied.add(safeName)
                copies.add(
                    source.copy(
                        id = newId,
                        name = safeName,
                        storedName = newStored,
                        sizeBytes = saved.sizeBytes,
                        durationMs = saved.metadata.durationMs.takeIf { it > 0L } ?: source.durationMs,
                        folderId = folderId,
                        favorite = false,
                        resumeMs = 0L,
                        lastOpenedAt = null,
                        addedAt = now,
                        createdAt = now,
                        modifiedAt = now,
                        contentHash = saved.contentHash,
                        deviceFilePath = null,
                        isInDownloads = false
                    )
                )
            }
            if (copies.isNotEmpty()) {
                mutex.withLock {
                    val latest = _state.value
                    val targetFolder = if (latest.folders.any { it.id == folderId }) folderId else ROOT_FOLDER_ID
                    val occ = latest.files.filter { it.folderId == targetFolder }.map { it.name }.toMutableList()
                    val finalized = copies.map { c ->
                        val resolved = availableFileName(c.name, occ)
                        occ.add(resolved)
                        c.copy(folderId = targetFolder, name = resolved)
                    }
                    val updated = syncItemsFromFiles(latest.copy(files = latest.files + finalized))
                    savePayload(updated)
                    _state.update {
                        updated.copy(
                            deviceScanProgress = it.deviceScanProgress,
                            storageBannerDismissed = it.storageBannerDismissed
                        )
                    }
                }
            }
            copies.size
        } catch (e: Exception) {
            copies.forEach { storage.deleteEntryFile(it.storedName) }
            throw e
        }
    }

    suspend fun duplicateItem(id: String) = withContext(Dispatchers.IO) {
        val (devMatch, sourceSnapshot) = mutex.withLock {
            val current = _state.value
            val libSource = current.files.find { it.id == id }
            val isDev = libSource == null && current.discoveredFiles.any { it.id == id }
            (if (isDev) id else null) to libSource
        }
        if (devMatch != null) {
            copyItems(setOf(devMatch), ROOT_FOLDER_ID)
            return@withContext
        }
        val source = sourceSnapshot ?: return@withContext
        if (source.isLinkedExternal) {
            throw IllegalStateException("External folder links cannot be duplicated here. Import as a local copy instead.")
        }
        val newItemId = newId("copy")
        val ext = source.storedName.substringAfterLast('.', FileTypeRegistry.extensionOf(source.name).ifBlank { "bin" })
        val storedName = "$newItemId.$ext"
        val sizeBytes = storage.copyEntryFile(source.storedName, storedName)
        try {
            mutex.withLock {
                val current = _state.value
                val liveFolderId = if (current.folders.any { it.id == source.folderId }) source.folderId else ROOT_FOLDER_ID
                val occupied = current.files.filter { it.folderId == liveFolderId }.map { it.name }
                val resolvedName = availableFileName(copyName(source.name), occupied)
                val now = System.currentTimeMillis()
                val copyEntry = source.copy(
                    id = newItemId,
                    name = resolvedName,
                    storedName = storedName,
                    folderId = liveFolderId,
                    sizeBytes = sizeBytes,
                    favorite = false,
                    resumeMs = 0L,
                    lastOpenedAt = null,
                    addedAt = now,
                    createdAt = now,
                    modifiedAt = now
                )
                val updated = syncItemsFromFiles(current.copy(files = current.files + copyEntry))
                savePayload(updated)
                _state.update {
                    updated.copy(
                        deviceScanProgress = it.deviceScanProgress,
                        storageBannerDismissed = it.storageBannerDismissed
                    )
                }
            }
        } catch (e: Exception) {
            storage.deleteEntryFile(storedName)
            throw e
        }
    }

    suspend fun deleteItems(ids: Set<String>): DeleteItemsResult = withContext(Dispatchers.IO) {
        val deviceTargets = mutex.withLock {
            _state.value.discoveredFiles.filter { it.id in ids }
        }
        val deletedDevicePaths = mutableSetOf<String>()
        val deletedDeviceIds = mutableSetOf<String>()
        val deviceDeleteErrors = mutableListOf<String>()
        if (deviceTargets.isNotEmpty()) {
            val targetFiles = deviceTargets.mapNotNull { it.deviceFilePath?.let(::File) }
            val batchResult = deviceScanner.deleteFiles(targetFiles)
            deviceDeleteErrors.addAll(batchResult.errors)
            for (entry in deviceTargets) {
                val path = entry.deviceFilePath ?: continue
                if (!File(path).exists()) {
                    deletedDevicePaths.add(path)
                    deletedDeviceIds.add(entry.id)
                    thumbnailCache.invalidate(entry.id)
                }
            }
            if (deletedDevicePaths.isNotEmpty()) {
                deviceScanner.removePathsFromIndex(deletedDevicePaths)
            }
        }

        val removedLibraryIds = mutableSetOf<String>()
        val recycleFailures = mutableListOf<String>()
        mutex.withLock {
            val current = _state.value
            val toRemove = current.files.filter { it.id in ids }
            val now = System.currentTimeMillis()
            val newRecycled = mutableListOf<RecycleBinEntry>()

            for (entry in toRemove) {
                if (entry.isLinkedExternal) {
                    // Removing a linked entry only unlinks it; the external original remains untouched.
                    removedLibraryIds.add(entry.id)
                    thumbnailCache.invalidate(entry.id)
                    continue
                }

                val recId = newId("rec")
                val ext = entry.storedName.substringAfterLast(
                    '.',
                    FileTypeRegistry.extensionOf(entry.name).ifBlank { "bin" }
                )
                val recFileName = "$recId.$ext"
                if (storage.moveFileToRecycleBin(entry.storedName, recFileName)) {
                    val pathLabel = current.folderPath(entry.folderId)
                        .joinToString(" / ") { it.name }
                        .ifBlank { "Library" }
                    newRecycled.add(
                        RecycleBinEntry(
                            id = recId,
                            entry = entry,
                            recycledFileName = recFileName,
                            deletedAt = now,
                            originalFolderId = entry.folderId,
                            originalFolderPath = pathLabel
                        )
                    )
                    removedLibraryIds.add(entry.id)
                    thumbnailCache.invalidate(entry.id)
                } else {
                    // Never permanently delete a file just because moving it to the Recycle Bin failed.
                    recycleFailures.add(entry.name)
                }
            }

            val allRemovedIds = removedLibraryIds + deletedDeviceIds
            val updatedPlaylists = current.playlists.map { playlist ->
                playlist.copy(itemIds = playlist.itemIds.filterNot { it in allRemovedIds })
            }
            val updated = syncItemsFromFiles(
                current.copy(
                    files = current.files.filterNot { it.id in removedLibraryIds },
                    discoveredFiles = current.discoveredFiles.filterNot { it.id in deletedDeviceIds },
                    deviceFileStates = current.deviceFileStates.filterKeys { it !in deletedDevicePaths },
                    recycleBin = newRecycled + current.recycleBin,
                    playlists = updatedPlaylists,
                    hashCache = current.hashCache.filterKeys { it !in allRemovedIds },
                    cacheBytes = cacheTotalBytes()
                )
            )
            savePayload(updated)
            _state.value = updated
        }

        DeleteItemsResult(
            removedIds = removedLibraryIds + deletedDeviceIds,
            recycleFailures = recycleFailures,
            deviceDeleteErrors = deviceDeleteErrors
        )
    }

    suspend fun syncDiscoveredAfterDeviceMutation(
        removedPaths: Set<String> = emptySet(),
        renamedPair: Pair<String, File>? = null
    ) = withContext(Dispatchers.IO) {
        if (removedPaths.isNotEmpty()) {
            deviceScanner.removePathsFromIndex(removedPaths)
        }
        if (renamedPair != null) {
            deviceScanner.replacePathInIndex(renamedPair.first, renamedPair.second)
        }
        if (_state.value.storagePermissionStatus == StoragePermissionStatus.GRANTED) {
            scanDeviceStorage(forceRefresh = false)
        }
    }

    suspend fun restoreFromRecycleBin(recycleIds: Set<String>): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val validFolderIds = current.folders.map { it.id }.toHashSet()
            val toRestore = current.recycleBin.filter { it.id in recycleIds }
            if (toRestore.isEmpty()) return@withLock 0

            val occupiedByFolder = current.files
                .groupBy { it.folderId }
                .mapValues { (_, list) -> list.map { it.name }.toMutableList() }
                .toMutableMap()

            val restoredEntries = mutableListOf<FileEntry>()
            val processedRecycleIds = mutableSetOf<String>()

            for (rec in toRestore) {
                val targetFolderId = if (rec.originalFolderId in validFolderIds) {
                    rec.originalFolderId
                } else {
                    ROOT_FOLDER_ID
                }
                val ext = rec.recycledFileName.substringAfterLast('.', FileTypeRegistry.extensionOf(rec.entry.name).ifBlank { "bin" })
                val targetStoredName = rec.entry.storedName.takeIf { it.isNotBlank() } ?: "${rec.entry.id}.$ext"
                if (storage.restoreFileFromRecycleBin(rec.recycledFileName, targetStoredName)) {
                    val occupied = occupiedByFolder.getOrPut(targetFolderId) { mutableListOf() }
                    val safeName = availableFileName(rec.entry.name, occupied)
                    occupied.add(safeName)
                    restoredEntries.add(
                        rec.entry.copy(
                            storedName = targetStoredName,
                            folderId = targetFolderId,
                            name = safeName
                        )
                    )
                    processedRecycleIds.add(rec.id)
                }
            }

            if (processedRecycleIds.isNotEmpty()) {
                val updated = syncItemsFromFiles(
                    current.copy(
                        files = current.files + restoredEntries,
                        recycleBin = current.recycleBin.filterNot { it.id in processedRecycleIds }
                    )
                )
                savePayload(updated)
                _state.value = updated
            }
            restoredEntries.size
        }
    }

    suspend fun deletePermanentlyFromRecycleBin(
        recycleIds: Set<String>
    ): RecycleBinDeleteResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val selected = current.recycleBin.filter { it.id in recycleIds }
            val deletedIds = mutableSetOf<String>()
            val failedNames = mutableListOf<String>()
            for (rec in selected) {
                if (storage.deleteRecycleFile(rec.recycledFileName)) {
                    deletedIds.add(rec.id)
                } else {
                    failedNames.add(rec.entry.name)
                }
            }
            if (deletedIds.isNotEmpty()) {
                val updated = current.copy(
                    recycleBin = current.recycleBin.filterNot { it.id in deletedIds }
                )
                savePayload(updated)
                _state.value = updated
            }
            RecycleBinDeleteResult(deletedCount = deletedIds.size, failedNames = failedNames)
        }
    }

    suspend fun emptyRecycleBin(): RecycleBinDeleteResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val deletedIds = mutableSetOf<String>()
            val failedNames = mutableListOf<String>()
            for (rec in current.recycleBin) {
                if (storage.deleteRecycleFile(rec.recycledFileName)) {
                    deletedIds.add(rec.id)
                } else {
                    failedNames.add(rec.entry.name)
                }
            }
            if (deletedIds.isNotEmpty()) {
                val updated = current.copy(
                    recycleBin = current.recycleBin.filterNot { it.id in deletedIds }
                )
                savePayload(updated)
                _state.value = updated
            }
            RecycleBinDeleteResult(deletedCount = deletedIds.size, failedNames = failedNames)
        }
    }

    fun collectScanCandidates(): List<ScannedFileCandidate> {
        val current = _state.value
        val seenPaths = HashSet<String>()
        val libraryCandidates = current.files.map { entry ->
            entry.deviceFilePath?.let { seenPaths.add(it) }
            val pathLabel = if (entry.isLinkedExternal) {
                "SAF · ${current.folderPath(entry.folderId).joinToString(" / ") { it.name }.ifBlank { "External" }}"
            } else {
                current.folderPath(entry.folderId).joinToString(" / ") { it.name }.ifBlank { "Library" }
            }
            ScannedFileCandidate(
                id = entry.id,
                name = entry.name,
                category = entry.category,
                mimeType = entry.mimeType,
                sizeBytes = entry.sizeBytes,
                modifiedAt = entry.modifiedAt.takeIf { it > 0L } ?: entry.addedAt,
                locationLabel = pathLabel,
                libraryFileId = entry.id,
                localFilePath = storage.resolveLocalFile(entry)?.absolutePath,
                externalUriString = entry.externalUri,
                isReadOnlyExternal = entry.isLinkedExternal
            )
        }
        val deviceCandidates = current.discoveredFiles.mapNotNull { entry ->
            val path = entry.deviceFilePath ?: return@mapNotNull null
            if (!seenPaths.add(path)) return@mapNotNull null
            ScannedFileCandidate(
                id = entry.id,
                name = entry.name,
                category = entry.category,
                mimeType = entry.mimeType,
                sizeBytes = entry.sizeBytes,
                modifiedAt = entry.modifiedAt.takeIf { it > 0L } ?: entry.addedAt,
                locationLabel = File(path).parent ?: "Shared storage",
                libraryFileId = null,
                localFilePath = path,
                externalUriString = null,
                isReadOnlyExternal = false
            )
        }
        return libraryCandidates + deviceCandidates
    }

    suspend fun saveDuplicateScanOutput(output: DuplicateScanOutput) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val liveIds = HashSet<String>(current.files.size + current.discoveredFiles.size).apply {
                current.files.forEach { add(it.id) }
                current.discoveredFiles.forEach { add(it.id) }
            }
            val prunedHashCache = output.updatedHashCache.filterKeys { it in liveIds }
            val updatedFiles = current.files.map { entry ->
                val cached = prunedHashCache[entry.id]
                if (cached != null && entry.contentHash != cached.sha256) {
                    entry.copy(contentHash = cached.sha256)
                } else {
                    entry
                }
            }
            val updatedHistory = (listOf(output.historyEntry) + current.duplicateHistory).take(30)
            val updated = syncItemsFromFiles(
                current.copy(
                    files = updatedFiles,
                    hashCache = prunedHashCache,
                    duplicateHistory = updatedHistory
                )
            )
            savePayload(updated)
            _state.update {
                updated.copy(
                    deviceScanProgress = it.deviceScanProgress,
                    storageBannerDismissed = it.storageBannerDismissed
                )
            }
        }
    }

    suspend fun extractArchiveIntoLibrary(
        archiveUri: Uri,
        targetFolderId: String,
        conflictStrategy: ArchiveConflictStrategy,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): ImportSummary = withContext(Dispatchers.IO) {
        val tempExtractDir = File(context.cacheDir, "zip_extract_${newId("ext")}").apply {
            deleteRecursively()
            mkdirs()
        }
        val stagedEntries = mutableListOf<Pair<FileEntry, String?>>()
        try {
            val result = archiveManager.extractZipToDirectory(
                uri = archiveUri,
                destDir = tempExtractDir,
                conflictStrategy = conflictStrategy,
                onProgress = onProgress
            )
            if (result.extractedFiles.isEmpty()) {
                return@withContext ImportSummary(0, result.skippedCount, emptyList())
            }
            val (resolvedFolder, existingSnapshot) = mutex.withLock {
                val cur = _state.value
                val folder = if (cur.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
                folder to cur.files.filter { it.folderId == folder }
            }

            var skippedCount = result.skippedCount
            val issues = mutableListOf<ImportIssue>()
            val destByLowerName = existingSnapshot.associateBy { it.name.lowercase(Locale.ROOT) }
            val occupiedNames = existingSnapshot.map { it.name }.toMutableList()

            for (extracted in result.extractedFiles) {
                currentCoroutineContext().ensureActive()
                val rawName = extracted.name
                val existing = destByLowerName[rawName.lowercase(Locale.ROOT)]
                if (existing != null && conflictStrategy == ArchiveConflictStrategy.SKIP) {
                    skippedCount++
                    continue
                }
                val replaceId = if (existing != null && conflictStrategy == ArchiveConflictStrategy.OVERWRITE) {
                    existing.id
                } else {
                    null
                }
                val finalName = when {
                    existing == null -> {
                        val unique = availableFileName(rawName, occupiedNames)
                        occupiedNames.add(unique)
                        unique
                    }
                    conflictStrategy == ArchiveConflictStrategy.OVERWRITE -> rawName
                    else -> {
                        val unique = availableFileName(rawName, occupiedNames)
                        occupiedNames.add(unique)
                        unique
                    }
                }
                val typeInfo = FileTypeRegistry.classify(finalName)
                val id = newId("zipf")
                val ext = typeInfo.extension.ifBlank { "bin" }
                val storedName = "$id.$ext"
                try {
                    val isMedia = typeInfo.category == FileCategory.VIDEO || typeInfo.category == FileCategory.AUDIO
                    val stored = storage.saveEntryFromUri(
                        uri = Uri.fromFile(extracted),
                        storedName = storedName,
                        extractMediaMeta = isMedia,
                        targetDir = storage.libraryDir
                    )
                    val now = System.currentTimeMillis()
                    stagedEntries.add(
                        FileEntry(
                            id = id,
                            name = finalName,
                            storedName = storedName,
                            category = typeInfo.category,
                            mimeType = stored.metadata.mimeType ?: typeInfo.mimeType,
                            sizeBytes = stored.sizeBytes,
                            durationMs = stored.metadata.durationMs,
                            folderId = resolvedFolder,
                            addedAt = now,
                            createdAt = now,
                            modifiedAt = now,
                            contentHash = stored.contentHash,
                            title = stored.metadata.title,
                            artist = stored.metadata.artist,
                            album = stored.metadata.album,
                            videoWidth = stored.metadata.videoWidth,
                            videoHeight = stored.metadata.videoHeight
                        ) to replaceId
                    )
                } catch (e: Exception) {
                    storage.deleteEntryFile(storedName)
                    issues.add(ImportIssue(rawName, e.message ?: "Failed to save extracted file."))
                }
            }

            if (stagedEntries.isNotEmpty()) {
                mutex.withLock {
                    val cur = _state.value
                    val liveFolder = if (cur.folders.any { it.id == resolvedFolder }) resolvedFolder else ROOT_FOLDER_ID
                    val replaceIds = stagedEntries.mapNotNull { it.second }.toSet()
                    cur.files.filter { it.id in replaceIds && !it.isLinkedExternal }.forEach {
                        storage.deleteEntryFile(it.storedName)
                    }
                    val remaining = cur.files.filterNot { it.id in replaceIds }
                    val finalOcc = remaining.filter { it.folderId == liveFolder }.map { it.name }.toMutableList()
                    val newlyCreated = stagedEntries.map { (entry, _) ->
                        val resolvedName = if (conflictStrategy == ArchiveConflictStrategy.OVERWRITE) {
                            entry.name
                        } else {
                            availableFileName(entry.name, finalOcc).also { finalOcc.add(it) }
                        }
                        entry.copy(folderId = liveFolder, name = resolvedName)
                    }
                    val updated = syncItemsFromFiles(cur.copy(files = remaining + newlyCreated))
                    savePayload(updated)
                    _state.update {
                        updated.copy(
                            deviceScanProgress = it.deviceScanProgress,
                            storageBannerDismissed = it.storageBannerDismissed
                        )
                    }
                }
            }

            ImportSummary(
                importedCount = stagedEntries.size,
                skippedDuplicates = skippedCount,
                issues = issues
            )
        } catch (ce: CancellationException) {
            stagedEntries.forEach { (entry, _) -> storage.deleteEntryFile(entry.storedName) }
            throw ce
        } catch (e: Exception) {
            stagedEntries.forEach { (entry, _) -> storage.deleteEntryFile(entry.storedName) }
            throw e
        } finally {
            tempExtractDir.deleteRecursively()
        }
    }

    suspend fun createZipFromEntries(
        entryIds: Set<String>,
        archiveName: String,
        targetFolderId: String = ROOT_FOLDER_ID,
        onProgress: (ArchiveProgress) -> Unit = {},
        extraEntries: List<FileEntry> = emptyList()
    ): FileEntry = withContext(Dispatchers.IO) {
        val current = mutex.withLock { _state.value }
        val trimmed = archiveName.trim().ifEmpty { "archive" }
        val zipDisplayBase = if (trimmed.lowercase(Locale.ROOT).endsWith(".zip")) trimmed else "$trimmed.zip"
        val resolvedFolder = if (current.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
        val occupied = current.files.filter { it.folderId == resolvedFolder }.map { it.name }
        val finalName = availableFileName(zipDisplayBase, occupied)

        val extraById = extraEntries.associateBy { it.id }
        val sources = entryIds.mapNotNull { eid ->
            val entry = current.files.find { it.id == eid }
                ?: current.discoveredFiles.find { it.id == eid }
                ?: extraById[eid]
                ?: return@mapNotNull null
            val uri = storage.resolveFileUri(entry) ?: return@mapNotNull null
            entry.name to uri
        }
        if (sources.isEmpty()) {
            throw IllegalStateException("None of the selected files are readable for compression.")
        }

        val id = newId("zip")
        val storedName = "$id.zip"
        val outputFile = storage.libraryFileFor(storedName)
        try {
            val sizeBytes = archiveManager.createZipFromSources(sources, outputFile, onProgress)
            val sha256 = storage.computeSha256ForFile(outputFile)
            val now = System.currentTimeMillis()
            val entry = FileEntry(
                id = id,
                name = finalName,
                storedName = storedName,
                category = FileCategory.ARCHIVE,
                mimeType = "application/zip",
                sizeBytes = sizeBytes,
                folderId = resolvedFolder,
                addedAt = now,
                createdAt = now,
                modifiedAt = now,
                contentHash = sha256
            )

            mutex.withLock {
                val latest = _state.value
                val liveFolder = if (latest.folders.any { it.id == resolvedFolder }) resolvedFolder else ROOT_FOLDER_ID
                val liveOcc = latest.files.filter { it.folderId == liveFolder }.map { it.name }
                val liveName = availableFileName(finalName, liveOcc)
                val finalEntry = entry.copy(folderId = liveFolder, name = liveName)
                val updatedCache = if (sha256 != null) {
                    latest.hashCache + (id to CachedFileHash(sizeBytes, now, sha256))
                } else {
                    latest.hashCache
                }
                val updated = syncItemsFromFiles(
                    latest.copy(
                        files = latest.files + finalEntry,
                        hashCache = updatedCache
                    )
                )
                savePayload(updated)
                _state.update {
                    updated.copy(
                        deviceScanProgress = it.deviceScanProgress,
                        storageBannerDismissed = it.storageBannerDismissed
                    )
                }
                finalEntry
            }
        } catch (e: Exception) {
            storage.deleteEntryFile(storedName)
            throw e
        }
    }

    suspend fun listSafDirectory(treeUri: Uri, dirUri: Uri = treeUri): List<SafDocumentNode> = withContext(Dispatchers.IO) {
        val treeUriString = treeUri.toString()
        val doc = if (dirUri == treeUri) {
            DocumentFile.fromTreeUri(context, treeUri)
        } else {
            DocumentFile.fromTreeUri(context, dirUri) ?: DocumentFile.fromSingleUri(context, dirUri)
        }
        if (doc == null || !doc.exists() || !doc.canRead()) {
            throw SecurityException("SAF folder permission revoked or folder is no longer accessible.")
        }

        val fastNodes = querySafChildrenFast(treeUri, doc.uri, treeUriString)
        val rawNodes = fastNodes ?: doc.listFiles().mapNotNull { child ->
            val name = child.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val isDir = child.isDirectory
            val info = if (isDir) null else FileTypeRegistry.classify(name, child.type)
            SafDocumentNode(
                uriString = child.uri.toString(),
                treeUriString = treeUriString,
                name = name,
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else child.length().coerceAtLeast(0L),
                modifiedAt = child.lastModified().coerceAtLeast(0L),
                mimeType = child.type ?: info?.mimeType,
                category = info?.category ?: FileCategory.OTHER,
                canWrite = child.canWrite(),
                canDelete = child.canWrite()
            )
        }
        rawNodes.sortedWith(compareBy<SafDocumentNode> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
    }

    private fun querySafChildrenFast(
        treeUri: Uri,
        parentDocUri: Uri,
        treeUriString: String
    ): List<SafDocumentNode>? {
        return try {
            val parentDocId = if (DocumentsContract.isDocumentUri(context, parentDocUri)) {
                DocumentsContract.getDocumentId(parentDocUri)
            } else {
                DocumentsContract.getTreeDocumentId(treeUri)
            }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_FLAGS
            )
            val nodes = mutableListOf<SafDocumentNode>()
            val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
                ?: return null
            cursor.use { c ->
                val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val flagsIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                while (c.moveToNext()) {
                    val docId = if (idIdx >= 0) c.getString(idIdx) else null
                    val name = if (nameIdx >= 0) c.getString(nameIdx)?.takeIf { it.isNotBlank() } else null
                    if (docId.isNullOrBlank() || name == null) continue
                    val rawMime = if (mimeIdx >= 0) c.getString(mimeIdx) else null
                    val isDir = rawMime == DocumentsContract.Document.MIME_TYPE_DIR
                    val info = if (isDir) null else FileTypeRegistry.classify(name, rawMime)
                    val size = if (!isDir && sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                    val modified = if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx).coerceAtLeast(0L) else 0L
                    val flags = if (flagsIdx >= 0 && !c.isNull(flagsIdx)) c.getInt(flagsIdx) else 0
                    val writable = (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0 ||
                        (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0
                    val deletable = (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    nodes.add(
                        SafDocumentNode(
                            uriString = childUri.toString(),
                            treeUriString = treeUriString,
                            name = name,
                            isDirectory = isDir,
                            sizeBytes = size,
                            modifiedAt = modified,
                            mimeType = rawMime ?: info?.mimeType,
                            category = info?.category ?: FileCategory.OTHER,
                            canWrite = writable,
                            canDelete = deletable
                        )
                    )
                }
            }
            nodes
        } catch (_: Exception) {
            null
        }
    }

    suspend fun canWriteSafDirectory(treeUri: Uri, dirUri: Uri = treeUri): Boolean = withContext(Dispatchers.IO) {
        try {
            val dir = if (dirUri == treeUri) {
                DocumentFile.fromTreeUri(context, treeUri)
            } else {
                DocumentFile.fromTreeUri(context, dirUri) ?: DocumentFile.fromSingleUri(context, dirUri)
            }
            dir != null && dir.exists() && dir.canWrite()
        } catch (_: Exception) {
            false
        }
    }

    suspend fun createSafSubfolder(parentUri: Uri, treeUri: Uri, name: String) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid folder name.")
        }
        val parent = (if (parentUri == treeUri) {
            DocumentFile.fromTreeUri(context, treeUri)
        } else {
            DocumentFile.fromTreeUri(context, parentUri) ?: DocumentFile.fromSingleUri(context, parentUri)
        }) ?: throw SecurityException("Cannot access parent folder.")
        if (!parent.canWrite()) {
            throw SecurityException("Write permission was not granted for this external folder.")
        }
        parent.createDirectory(trimmed) ?: throw IllegalStateException("Storage provider rejected folder creation.")
    }

    suspend fun renameSafDocument(docUri: Uri, newName: String) = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid name.")
        }
        val doc = DocumentFile.fromSingleUri(context, docUri)
            ?: throw SecurityException("Cannot access external item.")
        if (!doc.canWrite()) {
            throw SecurityException("Provider does not permit renaming this item.")
        }
        if (!doc.renameTo(trimmed)) {
            throw IllegalStateException("Storage provider could not rename this item.")
        }
    }

    suspend fun deleteSafDocument(docUri: Uri) = withContext(Dispatchers.IO) {
        val doc = DocumentFile.fromSingleUri(context, docUri)
            ?: throw SecurityException("Cannot access external item.")
        if (!doc.delete()) {
            throw IllegalStateException("Storage provider could not delete this item.")
        }
    }

    suspend fun createPlaylist(name: String, initialItemIds: List<String> = emptyList()) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) throw IllegalArgumentException("Enter a playlist name.")
            val current = _state.value
            if (current.playlists.any { it.name.equals(trimmed, ignoreCase = true) }) {
                throw IllegalArgumentException("A playlist with that name already exists.")
            }
            val playlist = SavedPlaylist(
                id = newId("pl"),
                name = trimmed,
                itemIds = initialItemIds.distinct(),
                createdAt = System.currentTimeMillis()
            )
            val updated = current.copy(playlists = current.playlists + playlist)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun addToPlaylist(playlistId: String, itemId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val updated = current.copy(
                playlists = current.playlists.map { pl ->
                    if (pl.id == playlistId && itemId !in pl.itemIds) {
                        pl.copy(itemIds = pl.itemIds + itemId)
                    } else {
                        pl
                    }
                }
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun removeFromPlaylist(playlistId: String, itemId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val updated = current.copy(
                playlists = current.playlists.map { pl ->
                    if (pl.id == playlistId) pl.copy(itemIds = pl.itemIds.filterNot { it == itemId }) else pl
                }
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val updated = current.copy(playlists = current.playlists.filterNot { it.id == playlistId })
            savePayload(updated)
            _state.value = updated
        }
    }

    private suspend fun collectTreeUris(
        dir: DocumentFile,
        depth: Int,
        counter: IntArray,
        out: MutableList<Uri>
    ) {
        currentCoroutineContext().ensureActive()
        if (depth > MAX_FOLDER_DEPTH) {
            throw IllegalStateException("The selected folder tree is too deep.")
        }
        for (entry in dir.listFiles()) {
            currentCoroutineContext().ensureActive()
            counter[0]++
            if (counter[0] > MAX_FOLDER_ENTRIES) {
                throw IllegalStateException("The selected folder contains too many entries.")
            }
            if (entry.isDirectory) {
                collectTreeUris(entry, depth + 1, counter, out)
            } else if (entry.isFile) {
                if (!entry.name.isNullOrBlank()) {
                    out.add(entry.uri)
                }
            }
        }
    }

    private suspend fun collectTreeDocs(
        dir: DocumentFile,
        depth: Int,
        counter: IntArray,
        out: MutableList<DocumentFile>
    ) {
        currentCoroutineContext().ensureActive()
        if (depth > MAX_FOLDER_DEPTH) {
            throw IllegalStateException("The selected folder tree is too deep.")
        }
        for (entry in dir.listFiles()) {
            currentCoroutineContext().ensureActive()
            counter[0]++
            if (counter[0] > MAX_FOLDER_ENTRIES) {
                throw IllegalStateException("The selected folder contains too many entries.")
            }
            if (entry.isDirectory) {
                collectTreeDocs(entry, depth + 1, counter, out)
            } else if (entry.isFile) {
                if (!entry.name.isNullOrBlank()) {
                    out.add(entry)
                }
            }
        }
    }

    private fun loadInternal(): LibraryState {
        val savedTheme = enumOrDefault(prefs.getString(THEME_KEY, null), ThemeMode.DARK)
        val userPrefs = loadUserPreferences()

        var migratedFromV1 = false
        val payloadV2 = try {
            val rawV2 = AtomicFileOps.readTextWithBackupFallback(metadataFileV2)
            when {
                rawV2 != null -> {
                    json.decodeFromString<PersistedLibraryPayloadV2>(rawV2)
                }
                metadataFileV1.exists() -> {
                    migratedFromV1 = true
                    val v1 = json.decodeFromString<PersistedLibraryPayload>(metadataFileV1.readText())
                    PersistedLibraryPayloadV2(
                        files = v1.items.map { FileEntry.fromMediaItem(it) },
                        folders = v1.folders,
                        playlists = v1.playlists,
                        linkedFolders = v1.linkedFolders
                    )
                }
                else -> PersistedLibraryPayloadV2()
            }
        } catch (_: Exception) {
            PersistedLibraryPayloadV2()
        }

        val normalizedFolders = normalizeFolderParents(
            listOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library")) +
                payloadV2.folders.filter { it.id != ROOT_FOLDER_ID }
        )
        val validFolderIds = normalizedFolders.map { it.id }.toHashSet()

        val verifiedFiles = payloadV2.files.mapNotNull { entry ->
            val resolvedFolderId = if (entry.folderId in validFolderIds) entry.folderId else ROOT_FOLDER_ID
            if (entry.isLinkedExternal) {
                entry.copy(folderId = resolvedFolderId)
            } else if (storage.hasEntryFile(entry.storedName)) {
                entry.copy(folderId = resolvedFolderId)
            } else {
                null
            }
        }

        val verifiedRecycleBin = payloadV2.recycleBin.filter { rec ->
            storage.recycleFileFor(rec.recycledFileName).exists()
        }

        val verifiedItems = verifiedFiles.mapNotNull { it.toMediaItemOrNull() }
        val validItemIds = verifiedItems.map { it.id }.toHashSet()
        val verifiedPlaylists = payloadV2.playlists.map { pl ->
            pl.copy(itemIds = pl.itemIds.filter { it in validItemIds })
        }

        val persistedUris = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toHashSet()
        val verifiedLinked = payloadV2.linkedFolders.map { linked ->
            linked.copy(permissionLost = linked.uri !in persistedUris)
        }

        val permStatus = permissionHelper.currentStatus()
        val cachedDiscovered = if (permStatus == StoragePermissionStatus.GRANTED) {
            deviceScanner.loadCachedIndexEntries(payloadV2.deviceFileStates)
        } else {
            emptyList()
        }

        val state = LibraryState(
            ready = true,
            items = verifiedItems,
            folders = normalizedFolders,
            playlists = verifiedPlaylists,
            linkedFolders = verifiedLinked,
            themeMode = savedTheme,
            preferences = userPrefs,
            cacheBytes = cacheTotalBytes(),
            files = verifiedFiles,
            recycleBin = verifiedRecycleBin,
            hashCache = payloadV2.hashCache,
            duplicateHistory = payloadV2.duplicateHistory,
            discoveredFiles = cachedDiscovered,
            storagePermissionStatus = permStatus,
            storageBannerDismissed = permissionHelper.isPromptDismissed(),
            deviceFileStates = payloadV2.deviceFileStates
        )
        if (migratedFromV1 || verifiedFiles.size != payloadV2.files.size || verifiedRecycleBin.size != payloadV2.recycleBin.size) {
            savePayload(state)
        }
        return state
    }

    private fun syncItemsFromFiles(state: LibraryState): LibraryState {
        return state.copy(items = state.files.mapNotNull { it.toMediaItemOrNull() })
    }

    private fun cacheTotalBytes(): Long {
        return thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
    }

    private fun loadUserPreferences(): UserPreferences {
        return UserPreferences(
            defaultSort = enumOrDefault(prefs.getString(PREF_DEFAULT_SORT, null), MediaSort.NAME),
            defaultLayout = enumOrDefault(prefs.getString(PREF_DEFAULT_LAYOUT, null), FileLayoutMode.LIST),
            defaultSpeed = prefs.getFloat(PREF_DEFAULT_SPEED, 1.0f).coerceIn(0.5f, 2.0f),
            autoResume = prefs.getBoolean(PREF_AUTO_RESUME, true),
            autoPlayNext = prefs.getBoolean(PREF_AUTO_PLAY_NEXT, true),
            backgroundAudioEnabled = prefs.getBoolean(PREF_BG_AUDIO, true),
            thumbnailsEnabled = prefs.getBoolean(PREF_THUMBNAILS, true),
            skipDuplicatesOnImport = prefs.getBoolean(PREF_SKIP_DUPLICATES, true),
            autoSyncLinkedFolders = prefs.getBoolean(PREF_AUTO_SYNC_SAF, false),
            confirmBeforeDelete = prefs.getBoolean(PREF_CONFIRM_DELETE, true),
            subtitleSize = enumOrDefault(prefs.getString(PREF_SUB_SIZE, null), SubtitleSize.MEDIUM),
            subtitlePosition = enumOrDefault(prefs.getString(PREF_SUB_POSITION, null), SubtitlePosition.BOTTOM),
            subtitleStyle = enumOrDefault(prefs.getString(PREF_SUB_STYLE, null), SubtitleStyle.BOX)
        )
    }

    private fun saveUserPreferences(userPrefs: UserPreferences) {
        prefs.edit()
            .putString(PREF_DEFAULT_SORT, userPrefs.defaultSort.name)
            .putString(PREF_DEFAULT_LAYOUT, userPrefs.defaultLayout.name)
            .putFloat(PREF_DEFAULT_SPEED, userPrefs.defaultSpeed)
            .putBoolean(PREF_AUTO_RESUME, userPrefs.autoResume)
            .putBoolean(PREF_AUTO_PLAY_NEXT, userPrefs.autoPlayNext)
            .putBoolean(PREF_BG_AUDIO, userPrefs.backgroundAudioEnabled)
            .putBoolean(PREF_THUMBNAILS, userPrefs.thumbnailsEnabled)
            .putBoolean(PREF_SKIP_DUPLICATES, userPrefs.skipDuplicatesOnImport)
            .putBoolean(PREF_AUTO_SYNC_SAF, userPrefs.autoSyncLinkedFolders)
            .putBoolean(PREF_CONFIRM_DELETE, userPrefs.confirmBeforeDelete)
            .putString(PREF_SUB_SIZE, userPrefs.subtitleSize.name)
            .putString(PREF_SUB_POSITION, userPrefs.subtitlePosition.name)
            .putString(PREF_SUB_STYLE, userPrefs.subtitleStyle.name)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return try {
            enumValueOf<T>(raw)
        } catch (_: Exception) {
            fallback
        }
    }

    private fun normalizeFolderParents(raw: List<LibraryFolder>): List<LibraryFolder> {
        val seen = HashSet<String>().apply { add(ROOT_FOLDER_ID) }
        val filtered = mutableListOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library"))
        for (folder in raw) {
            if (folder.id == ROOT_FOLDER_ID || !seen.add(folder.id)) continue
            filtered.add(folder)
        }
        val ids = filtered.map { it.id }.toHashSet()
        for (i in 1 until filtered.size) {
            val pid = filtered[i].parentId
            if (pid == null || pid !in ids || pid == filtered[i].id) {
                filtered[i] = filtered[i].copy(parentId = ROOT_FOLDER_ID)
            }
        }
        for (i in 1 until filtered.size) {
            val visited = hashSetOf(filtered[i].id)
            var pid = filtered[i].parentId
            var cycle = false
            while (pid != null && pid != ROOT_FOLDER_ID) {
                if (!visited.add(pid)) {
                    cycle = true
                    break
                }
                pid = filtered.find { it.id == pid }?.parentId ?: ROOT_FOLDER_ID
            }
            if (cycle) {
                filtered[i] = filtered[i].copy(parentId = ROOT_FOLDER_ID)
            }
        }
        return filtered
    }

    private fun copyName(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) "$name copy" else "${name.substring(0, dot)} copy${name.substring(dot)}"
    }

    private fun availableFileName(desired: String, existingNames: Collection<String>): String {
        val lowerExisting = existingNames.map { it.lowercase(Locale.ROOT) }.toHashSet()
        if (desired.lowercase(Locale.ROOT) !in lowerExisting) return desired
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var suffix = 2
        while (true) {
            val candidate = "$base ($suffix)$ext"
            if (candidate.lowercase(Locale.ROOT) !in lowerExisting) return candidate
            suffix++
        }
    }

    private fun availableFolderName(
        name: String,
        parentId: String,
        excludingId: String,
        folders: List<LibraryFolder>
    ): String {
        var candidate = name
        var suffix = 2
        while (folders.any {
                it.id != excludingId &&
                    it.parentId == parentId &&
                    it.name.equals(candidate, ignoreCase = true)
            }
        ) {
            candidate = "$name ($suffix)"
            suffix++
        }
        return candidate
    }

    private fun savePayload(state: LibraryState) {
        try {
            val payloadV2 = PersistedLibraryPayloadV2(
                files = state.files,
                folders = state.folders.filter { it.id != ROOT_FOLDER_ID },
                playlists = state.playlists,
                linkedFolders = state.linkedFolders,
                recycleBin = state.recycleBin,
                hashCache = state.hashCache,
                duplicateHistory = state.duplicateHistory,
                deviceFileStates = state.deviceFileStates
            )
            AtomicFileOps.writeTextAtomically(metadataFileV2, json.encodeToString(payloadV2))
        } catch (_: Exception) {
            // Preserve existing file on write failure
        }
    }

    private fun newId(prefix: String): String =
        "${prefix}_${System.currentTimeMillis().toString(36)}_${UUID.randomUUID().toString().take(6)}"

    companion object {
        private const val PREFS_NAME = "pd_player_prefs"
        private const val THEME_KEY = "pd_player_theme_mode"
        private const val PREF_DEFAULT_SORT = "pd_default_sort"
        private const val PREF_DEFAULT_LAYOUT = "pd_default_layout"
        private const val PREF_DEFAULT_SPEED = "pd_default_speed"
        private const val PREF_AUTO_RESUME = "pd_auto_resume"
        private const val PREF_AUTO_PLAY_NEXT = "pd_auto_play_next"
        private const val PREF_BG_AUDIO = "pd_bg_audio"
        private const val PREF_THUMBNAILS = "pd_thumbnails"
        private const val PREF_SKIP_DUPLICATES = "pd_skip_duplicates"
        private const val PREF_AUTO_SYNC_SAF = "pd_auto_sync_saf"
        private const val PREF_CONFIRM_DELETE = "pd_confirm_delete"
        private const val PREF_SUB_SIZE = "pd_sub_size"
        private const val PREF_SUB_POSITION = "pd_sub_position"
        private const val PREF_SUB_STYLE = "pd_sub_style"
        private const val LIBRARY_FILE_NAME_V1 = "pd_player_library_v1.json"
        private const val LIBRARY_FILE_NAME_V2 = "pd_player_library_v2.json"
        private const val MAX_FOLDER_DEPTH = 64
        private const val MAX_FOLDER_ENTRIES = 20_000
    }
}
