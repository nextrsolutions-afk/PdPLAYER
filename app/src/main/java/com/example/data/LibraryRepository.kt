package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.model.ArchiveConflictStrategy
import com.example.model.ArchiveProgress
import com.example.model.CachedFileHash
import com.example.model.DeviceCollectionFilter
import com.example.model.DeviceDirectoryNode
import com.example.model.DeviceScanState
import com.example.model.DeviceStorageIndexStats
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
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.model.StoragePermissionStatus
import com.example.model.SubtitlePosition
import com.example.model.SubtitleSize
import com.example.model.SubtitleStyle
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import com.example.model.mediaKindForName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class LibraryState(
    val ready: Boolean = false,
    val items: List<MediaItem> = emptyList(),
    val files: List<FileEntry> = emptyList(),
    val folders: List<LibraryFolder> = listOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library")),
    val playlists: List<SavedPlaylist> = emptyList(),
    val linkedFolders: List<LinkedFolder> = emptyList(),
    val recycleBin: List<RecycleBinEntry> = emptyList(),
    val hashCache: Map<String, CachedFileHash> = emptyMap(),
    val duplicateHistory: List<DuplicateScanHistoryEntry> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.DARK,
    val preferences: UserPreferences = UserPreferences(),
    val cacheBytes: Long = 0L,
    val permissionStatus: StoragePermissionStatus = StoragePermissionStatus(),
    val deviceScanState: DeviceScanState = DeviceScanState(),
    val deviceStats: DeviceStorageIndexStats = DeviceStorageIndexStats(),
    val deviceMediaItems: List<MediaItem> = emptyList(),
    val deviceStorageRoots: List<String> = emptyList()
) {
    val totalStorageBytes: Long
        get() = if (files.isNotEmpty()) {
            files.filter { !it.isLinkedExternal }.sumOf { it.sizeBytes }
        } else {
            items.filter { !it.isLinkedExternal }.sumOf { it.sizeBytes }
        }

    val totalDisplayBytes: Long
        get() = if (files.isNotEmpty()) files.sumOf { it.sizeBytes } else items.sumOf { it.sizeBytes }

    val recentlyPlayed: List<MediaItem>
        get() = itemsFor(recentOnly = true)

    val recentlyAdded: List<MediaItem>
        get() = (items + deviceMediaItems)
            .distinctBy { it.externalPath ?: it.id }
            .sortedByDescending { it.addedAt }

    val recentlyAddedFiles: List<FileEntry>
        get() = files.sortedByDescending { it.addedAt }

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

    val effectiveFiles: List<FileEntry>
        get() = if (files.isNotEmpty() || items.isEmpty()) {
            files
        } else {
            items.map { FileEntry.fromMediaItem(it) }
        }

    fun filesFor(
        category: FileCategory? = null,
        folderId: String? = null,
        favoritesOnly: Boolean = false,
        recentOnly: Boolean = false
    ): List<FileEntry> {
        val filtered = effectiveFiles.filter { entry ->
            if (category != null && entry.category != category) return@filter false
            if (folderId != null && entry.folderId != folderId) return@filter false
            if (favoritesOnly && !entry.favorite) return@filter false
            if (recentOnly && entry.lastOpenedAt == null) return@filter false
            true
        }
        return if (recentOnly) {
            filtered.sortedByDescending { it.lastOpenedAt ?: 0L }
        } else {
            filtered.sortedBy { (it.title ?: it.name).lowercase(Locale.ROOT) }
        }
    }

    fun itemsFor(
        kind: MediaKind? = null,
        folderId: String? = null,
        favoritesOnly: Boolean = false,
        recentOnly: Boolean = false
    ): List<MediaItem> {
        val pool = if (folderId == null && deviceMediaItems.isNotEmpty()) {
            (items + deviceMediaItems).distinctBy { it.externalPath ?: it.id }
        } else {
            items
        }
        val filtered = pool.filter { item ->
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
}

class LibraryRepository(
    private val context: Context,
    rootsProvider: (() -> List<File>)? = null
) {

    val storage = MediaStorage(context)
    val thumbnailCache = MediaThumbnailCache(context)
    val thumbnailLoader = ThumbnailLoader(context)
    val storageAnalyzer = StorageAnalyzer(context)
    val duplicateDetector = DuplicateDetector(storage)
    val installedAppsRepo = InstalledAppsRepository(context)
    val archiveManager = ArchiveManager(context)
    val deviceIndex = DeviceFileIndex(context)
    val deviceScanner = DeviceStorageScanner(
        context = context,
        index = deviceIndex,
        rootsProvider = rootsProvider ?: { DeviceStorageScanner.defaultStorageRoots(context) }
    )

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
    private val metadataFile: File
        get() = File(context.filesDir, LIBRARY_FILE_NAME)
    private val v2MetadataFile: File
        get() = File(context.filesDir, LIBRARY_V2_FILE_NAME)

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    fun resolvePlayableUri(item: MediaItem): Uri? {
        val provider = sourceProviders.firstOrNull { it.owns(item) }
        return provider?.resolveUri(item) ?: storage.uriForItem(item)
    }

    fun resolveFileUri(entry: FileEntry): Uri? = storage.uriForEntry(entry)

    fun resolveLocalFile(entry: FileEntry): File? = storage.resolveLocalFile(entry)

    fun findFileEntryById(id: String): FileEntry? {
        return _state.value.files.find { it.id == id } ?: deviceIndex.queryById(id)
    }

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
        val bytes = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
        mutex.withLock {
            _state.value = _state.value.copy(cacheBytes = bytes)
        }
    }

    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        thumbnailLoader.clear()
        val reclaimed = thumbnailCache.clearAll() + storage.cleanupTempFiles()
        val remaining = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
        mutex.withLock {
            _state.value = _state.value.copy(cacheBytes = remaining)
        }
        reclaimed
    }

    suspend fun clearPlaybackHistory() = withContext(Dispatchers.IO) {
        deviceIndex.clearPlaybackMeta()
        mutex.withLock {
            val current = _state.value
            val clearedItems = current.items.map { item ->
                item.copy(lastPlayedAt = null, resumeMs = 0L)
            }
            val clearedFiles = current.files.map { entry ->
                entry.copy(lastOpenedAt = null, resumeMs = 0L)
            }
            val refreshedDeviceMedia = if (current.permissionStatus.isGranted) {
                deviceIndex.queryMediaItems()
            } else {
                emptyList()
            }
            val updated = current.copy(
                items = clearedItems,
                files = clearedFiles,
                deviceMediaItems = refreshedDeviceMedia
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun refreshStoragePermissionStatus(wasExplicitRequest: Boolean = false): StoragePermissionStatus =
        withContext(Dispatchers.IO) {
            if (wasExplicitRequest) {
                prefs.edit().putBoolean(PREF_PERM_REQUESTED_BEFORE, true).apply()
            }
            val wasGrantedBefore = prefs.getBoolean(PREF_PERM_GRANTED_BEFORE, false)
            val wasRequestedBefore = prefs.getBoolean(PREF_PERM_REQUESTED_BEFORE, false)
            val status = StoragePermissionHelper.getPermissionStatus(
                context = context,
                wasPreviouslyGranted = wasGrantedBefore,
                wasPreviouslyRequested = wasRequestedBefore
            )
            if (status.isGranted) {
                prefs.edit().putBoolean(PREF_PERM_GRANTED_BEFORE, true).apply()
            } else if (wasGrantedBefore) {
                // Permission was revoked by user in system settings; clear external index cache safely
                deviceIndex.clearAllFiles()
            }

            val roots = if (status.isGranted) deviceScanner.availableRoots().map { it.absolutePath } else emptyList()
            val stats = if (status.isGranted) deviceIndex.queryStats() else DeviceStorageIndexStats()
            val media = if (status.isGranted) deviceIndex.queryMediaItems() else emptyList()

            mutex.withLock {
                val cur = _state.value
                _state.value = cur.copy(
                    permissionStatus = status,
                    deviceStorageRoots = roots,
                    deviceStats = stats,
                    deviceMediaItems = media,
                    deviceScanState = if (status.isGranted) {
                        cur.deviceScanState.copy(
                            totalIndexedFiles = stats.totalFiles,
                            totalIndexedBytes = stats.totalBytes,
                            error = null
                        )
                    } else {
                        DeviceScanState()
                    }
                )
            }
            status
        }

    suspend fun scanDeviceStorage(incremental: Boolean = true): DeviceStorageIndexStats = withContext(Dispatchers.IO) {
        val status = refreshStoragePermissionStatus()
        if (!status.isGranted) {
            return@withContext DeviceStorageIndexStats()
        }
        mutex.withLock {
            val cur = _state.value
            _state.value = cur.copy(
                deviceScanState = cur.deviceScanState.copy(isScanning = true, error = null)
            )
        }
        try {
            val stats = deviceScanner.scanAll(incremental = incremental) { progress ->
                val cur = _state.value
                _state.value = cur.copy(deviceScanState = progress)
            }
            val media = deviceIndex.queryMediaItems()
            val roots = deviceScanner.availableRoots().map { it.absolutePath }
            mutex.withLock {
                val cur = _state.value
                _state.value = cur.copy(
                    deviceStats = stats,
                    deviceMediaItems = media,
                    deviceStorageRoots = roots,
                    deviceScanState = cur.deviceScanState.copy(
                        isScanning = false,
                        totalIndexedFiles = stats.totalFiles,
                        totalIndexedBytes = stats.totalBytes,
                        lastScanAt = System.currentTimeMillis(),
                        error = null
                    )
                )
            }
            stats
        } catch (ce: CancellationException) {
            val stats = deviceIndex.queryStats()
            mutex.withLock {
                val cur = _state.value
                _state.value = cur.copy(
                    deviceStats = stats,
                    deviceMediaItems = deviceIndex.queryMediaItems(),
                    deviceScanState = cur.deviceScanState.copy(
                        isScanning = false,
                        totalIndexedFiles = stats.totalFiles,
                        totalIndexedBytes = stats.totalBytes
                    )
                )
            }
            throw ce
        } catch (e: Exception) {
            mutex.withLock {
                val cur = _state.value
                _state.value = cur.copy(
                    deviceScanState = cur.deviceScanState.copy(
                        isScanning = false,
                        error = e.message ?: "Device storage scan failed."
                    )
                )
            }
            throw e
        }
    }

    suspend fun queryDeviceFilesPage(
        collection: DeviceCollectionFilter = DeviceCollectionFilter.ALL,
        folderPath: String? = null,
        query: String = "",
        sortField: SortField = SortField.NAME,
        sortDirection: SortDirection = SortDirection.ASC,
        favoritesOnly: Boolean = false,
        openedRecentOnly: Boolean = false,
        limit: Int = DeviceFileIndex.DEFAULT_PAGE_SIZE,
        offset: Int = 0
    ): Pair<List<FileEntry>, Int> = withContext(Dispatchers.IO) {
        if (!_state.value.permissionStatus.isGranted) return@withContext emptyList<FileEntry>() to 0
        val items = deviceIndex.queryPaged(
            collection = collection,
            folderPath = folderPath,
            query = query,
            sortField = sortField,
            sortDirection = sortDirection,
            favoritesOnly = favoritesOnly,
            openedRecentOnly = openedRecentOnly,
            limit = limit,
            offset = offset
        )
        val total = deviceIndex.countMatching(
            collection = collection,
            folderPath = folderPath,
            query = query,
            favoritesOnly = favoritesOnly,
            openedRecentOnly = openedRecentOnly
        )
        items to total
    }

    suspend fun browseDeviceDirectory(path: String?, showHidden: Boolean = false): DirectoryListingResult =
        withContext(Dispatchers.IO) {
            val roots = deviceScanner.availableRoots()
            val targetDir = path?.let { File(it) } ?: roots.firstOrNull()
                ?: return@withContext DirectoryListingResult(
                    currentPath = "",
                    isProtectedBlocked = true,
                    protectedReason = "No shared storage volume is currently readable."
                )
            deviceScanner.listDirectory(targetDir, showHidden = showHidden)
        }

    suspend fun createDeviceFolder(parentPath: String, name: String): DeviceDirectoryNode =
        withContext(Dispatchers.IO) {
            val dir = storage.createDeviceDirectory(File(parentPath), name)
            DeviceDirectoryNode(
                path = dir.absolutePath,
                name = dir.name,
                childFileCount = 0,
                childDirCount = 0,
                modifiedAt = dir.lastModified(),
                isProtected = false,
                isReadable = true
            )
        }

    suspend fun createDeviceTextFile(parentPath: String, fileName: String, content: String): FileEntry =
        withContext(Dispatchers.IO) {
            val created = storage.createDeviceTextFile(File(parentPath), fileName, content)
            val isDl = DeviceStorageScanner.isDownloadsPath(parentPath)
            val entry = deviceIndex.insertSingleFile(created, isDownload = isDl)
            refreshDeviceStatsInState()
            entry
        }

    suspend fun renameDeviceEntry(entry: FileEntry, newName: String): FileEntry = withContext(Dispatchers.IO) {
        val oldPath = entry.externalPath ?: throw IllegalArgumentException("File path missing.")
        val renamed = storage.renameDeviceFile(File(oldPath), newName)
        val isDl = DeviceStorageScanner.isDownloadsPath(renamed.parentFile?.absolutePath ?: "")
        deviceIndex.renameOrMovePath(oldPath, renamed, isDownload = isDl)
        thumbnailCache.invalidate(entry.id)
        thumbnailLoader.evict(entry.id)
        refreshDeviceStatsInState()
        deviceIndex.queryByPath(renamed.absolutePath) ?: entry.copy(
            id = DeviceFileIndex.deterministicIdForPath(renamed.absolutePath),
            name = renamed.name,
            externalPath = renamed.absolutePath
        )
    }

    suspend fun renameDeviceDirectory(dirPath: String, newName: String): File = withContext(Dispatchers.IO) {
        val dir = File(dirPath)
        val renamed = storage.renameDeviceFile(dir, newName)
        deviceIndex.deleteUnderDirectory(dirPath)
        refreshDeviceStatsInState()
        renamed
    }

    suspend fun copyDeviceEntries(entries: List<FileEntry>, targetDirPath: String): Int = withContext(Dispatchers.IO) {
        val destDir = File(targetDirPath)
        val isDl = DeviceStorageScanner.isDownloadsPath(targetDirPath)
        var count = 0
        for (entry in entries) {
            val path = entry.externalPath ?: continue
            val copied = storage.copyDeviceFile(File(path), destDir)
            deviceIndex.insertSingleFile(copied, isDownload = isDl)
            count++
        }
        if (count > 0) refreshDeviceStatsInState()
        count
    }

    suspend fun moveDeviceEntries(entries: List<FileEntry>, targetDirPath: String): Int = withContext(Dispatchers.IO) {
        val destDir = File(targetDirPath)
        val isDl = DeviceStorageScanner.isDownloadsPath(targetDirPath)
        var count = 0
        for (entry in entries) {
            val oldPath = entry.externalPath ?: continue
            val moved = storage.moveDeviceFile(File(oldPath), destDir)
            deviceIndex.renameOrMovePath(oldPath, moved, isDownload = isDl)
            thumbnailCache.invalidate(entry.id)
            thumbnailLoader.evict(entry.id)
            count++
        }
        if (count > 0) refreshDeviceStatsInState()
        count
    }

    suspend fun deleteDeviceEntries(entries: List<FileEntry>): Int = withContext(Dispatchers.IO) {
        val deletedPaths = mutableListOf<String>()
        for (entry in entries) {
            val path = entry.externalPath ?: continue
            if (storage.deleteDeviceFile(File(path))) {
                deletedPaths.add(path)
                thumbnailCache.invalidate(entry.id)
                thumbnailLoader.evict(entry.id)
            }
        }
        if (deletedPaths.isNotEmpty()) {
            deviceIndex.deleteByPaths(deletedPaths)
            refreshDeviceStatsInState()
        }
        deletedPaths.size
    }

    suspend fun deleteDeviceDirectory(dirPath: String): Boolean = withContext(Dispatchers.IO) {
        val deleted = storage.deleteDeviceFile(File(dirPath))
        if (deleted) {
            deviceIndex.deleteUnderDirectory(dirPath)
            refreshDeviceStatsInState()
        }
        deleted
    }

    private suspend fun refreshDeviceStatsInState() {
        val stats = deviceIndex.queryStats()
        val media = deviceIndex.queryMediaItems()
        mutex.withLock {
            val cur = _state.value
            _state.value = cur.copy(
                deviceStats = stats,
                deviceMediaItems = media,
                deviceScanState = cur.deviceScanState.copy(
                    totalIndexedFiles = stats.totalFiles,
                    totalIndexedBytes = stats.totalBytes
                )
            )
        }
    }

    suspend fun createTextFile(
        name: String,
        content: String,
        folderId: String = ROOT_FOLDER_ID
    ): FileEntry = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..")) {
            throw IllegalArgumentException("Enter a valid file name.")
        }
        mutex.withLock {
            val current = _state.value
            val targetFolderId = if (current.folders.any { it.id == folderId }) folderId else ROOT_FOLDER_ID
            if (current.files.any { it.folderId == targetFolderId && it.name.equals(trimmed, ignoreCase = true) }) {
                throw IllegalArgumentException("A file named $trimmed already exists in this folder.")
            }
            val typeInfo = FileTypeRegistry.classify(trimmed)
            val ext = FileTypeRegistry.extensionOf(trimmed).ifBlank { "txt" }
            val id = newId("doc")
            val storedName = "$id.$ext"
            val result = storage.writeLibraryTextFile(storedName, content)
            val now = System.currentTimeMillis()
            val entry = FileEntry(
                id = id,
                name = trimmed,
                storedName = storedName,
                category = typeInfo.category,
                mimeType = typeInfo.mimeType,
                sizeBytes = result.sizeBytes,
                folderId = targetFolderId,
                addedAt = now,
                createdAt = now,
                modifiedAt = now,
                contentHash = result.contentHash
            )
            val updated = current.copy(files = current.files + entry)
            savePayload(updated)
            _state.value = updated
            entry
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
        val newItems = mutableListOf<MediaItem>()
        val newFiles = mutableListOf<FileEntry>()
        val issues = mutableListOf<ImportIssue>()
        var skippedDuplicates = 0
        var cancelled = false

        try {
            for (uri in uris) {
                currentCoroutineContext().ensureActive()
                val (name, sizeHint) = storage.queryDisplayNameAndSize(uri)
                val hintedMime = try {
                    context.contentResolver.getType(uri)
                } catch (_: Exception) {
                    null
                }
                val typeInfo = FileTypeRegistry.classify(name, hintedMime)
                val kind = mediaKindForName(name) ?: when (typeInfo.category) {
                    FileCategory.VIDEO -> MediaKind.VIDEO
                    FileCategory.AUDIO -> MediaKind.AUDIO
                    else -> null
                }
                if (skipDuplicates && sizeHint > 0L && (name.lowercase(Locale.ROOT) to sizeHint) in existingNames) {
                    skippedDuplicates++
                    continue
                }
                val ext = name.substringAfterLast('.', if (kind != null) "media" else "bin").lowercase(Locale.ROOT)
                val id = newId(if (kind != null) "media" else "file")
                val storedName = "$id.$ext"
                try {
                    val result = if (kind != null) {
                        storage.saveFromUri(uri, storedName)
                    } else {
                        storage.saveLibraryFileFromUri(uri, storedName)
                    }
                    if (skipDuplicates && result.contentHash in existingHashes) {
                        storage.deleteMediaFile(storedName)
                        skippedDuplicates++
                        continue
                    }
                    existingHashes.add(result.contentHash)
                    existingNames.add(name.lowercase(Locale.ROOT) to result.sizeBytes)
                    val now = System.currentTimeMillis()
                    val entry = FileEntry(
                        id = id,
                        name = name,
                        storedName = storedName,
                        category = typeInfo.category,
                        mimeType = result.metadata.mimeType ?: typeInfo.mimeType,
                        sizeBytes = result.sizeBytes,
                        durationMs = result.metadata.durationMs,
                        folderId = targetFolderId,
                        favorite = false,
                        resumeMs = 0L,
                        addedAt = now,
                        createdAt = now,
                        modifiedAt = now,
                        contentHash = result.contentHash,
                        title = result.metadata.title,
                        artist = result.metadata.artist,
                        album = result.metadata.album,
                        videoWidth = result.metadata.videoWidth,
                        videoHeight = result.metadata.videoHeight
                    )
                    newFiles.add(entry)
                    if (kind != null) {
                        newItems.add(
                            MediaItem(
                                id = id,
                                name = name,
                                storedName = storedName,
                                kind = kind,
                                sizeBytes = result.sizeBytes,
                                durationMs = result.metadata.durationMs,
                                folderId = targetFolderId,
                                favorite = false,
                                resumeMs = 0L,
                                addedAt = now,
                                contentHash = result.contentHash,
                                title = result.metadata.title,
                                artist = result.metadata.artist,
                                album = result.metadata.album,
                                mimeType = result.metadata.mimeType,
                                videoWidth = result.metadata.videoWidth,
                                videoHeight = result.metadata.videoHeight
                            )
                        )
                    }
                } catch (ce: CancellationException) {
                    storage.deleteMediaFile(storedName)
                    throw ce
                } catch (e: Exception) {
                    storage.deleteMediaFile(storedName)
                    issues.add(ImportIssue(name, e.message ?: "Could not import this file."))
                }
            }
        } catch (_: CancellationException) {
            cancelled = true
        }

        if (newFiles.isNotEmpty()) {
            mutex.withLock {
                val latest = _state.value
                val resolvedFolder = if (latest.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
                val mergedFiles = newFiles.map { it.copy(folderId = resolvedFolder) }
                val mergedItems = newItems.map { it.copy(folderId = resolvedFolder) }
                val updated = latest.copy(
                    items = latest.items + mergedItems,
                    files = latest.files + mergedFiles
                )
                savePayload(updated)
                _state.value = updated
            }
        }

        ImportSummary(
            importedCount = newFiles.size,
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
            collectTreeMediaUris(rootDoc, depth = 0, counter = intArrayOf(0), out = collectedUris)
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
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Some providers grant transient access or reject persistable flags; continue if readable.
        }

        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext ImportSummary(0, 0, listOf(ImportIssue("Folder", "Could not access selected folder.")))
        val folderName = rootDoc.name?.takeIf { it.isNotBlank() } ?: "External folder"
        val treeUriString = treeUri.toString()

        val scannedDocs = mutableListOf<DocumentFile>()
        val issues = mutableListOf<ImportIssue>()
        try {
            collectTreeMediaDocs(rootDoc, depth = 0, counter = intArrayOf(0), out = scannedDocs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            issues.add(ImportIssue(folderName, e.message ?: "Could not scan folder."))
        }

        val currentSnapshot = mutex.withLock { _state.value }
        val existingUris = currentSnapshot.items.mapNotNull { it.externalUri }.toHashSet()
        val existingLinked = currentSnapshot.linkedFolders.find { it.uri == treeUriString }
        val targetFolderId = existingLinked?.folderId ?: newId("folder")
        val addedItems = mutableListOf<MediaItem>()
        val addedFiles = mutableListOf<FileEntry>()
        val now = System.currentTimeMillis()

        for (doc in scannedDocs) {
            currentCoroutineContext().ensureActive()
            val docUriStr = doc.uri.toString()
            if (docUriStr in existingUris) continue
            val docName = doc.name ?: continue
            val kind = mediaKindForName(docName) ?: continue
            val typeInfo = FileTypeRegistry.classify(docName, doc.type)
            val metadata = storage.extractMetadata(doc.uri)
            val id = newId("ext")
            val sizeBytes = doc.length().coerceAtLeast(0L)
            val modifiedAt = doc.lastModified().takeIf { it > 0L } ?: now
            addedItems.add(
                MediaItem(
                    id = id,
                    name = docName,
                    storedName = "",
                    kind = kind,
                    sizeBytes = sizeBytes,
                    durationMs = metadata.durationMs,
                    folderId = targetFolderId,
                    favorite = false,
                    resumeMs = 0L,
                    addedAt = now,
                    externalUri = docUriStr,
                    sourceTreeUri = treeUriString,
                    title = metadata.title,
                    artist = metadata.artist,
                    album = metadata.album,
                    mimeType = metadata.mimeType,
                    videoWidth = metadata.videoWidth,
                    videoHeight = metadata.videoHeight
                )
            )
            addedFiles.add(
                FileEntry(
                    id = id,
                    name = docName,
                    storedName = "",
                    category = typeInfo.category,
                    mimeType = metadata.mimeType ?: typeInfo.mimeType,
                    sizeBytes = sizeBytes,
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

            val finalAddedItems = addedItems.map { it.copy(folderId = resolvedFolderId) }
            val finalAddedFiles = addedFiles.map { it.copy(folderId = resolvedFolderId) }
            val updatedLinked = if (latestLinked != null) {
                current.linkedFolders.map {
                    if (it.uri == treeUriString) it.copy(lastSyncedAt = now, permissionLost = false) else it
                }
            } else {
                current.linkedFolders + LinkedFolder(
                    uri = treeUriString,
                    displayName = folderName,
                    folderId = resolvedFolderId,
                    addedAt = now,
                    lastSyncedAt = now,
                    permissionLost = false
                )
            }

            val updated = current.copy(
                items = current.items + finalAddedItems,
                files = current.files + finalAddedFiles,
                linkedFolders = updatedLinked
            )
            savePayload(updated)
            _state.value = updated
            ImportSummary(
                importedCount = finalAddedFiles.size,
                skippedDuplicates = (scannedDocs.size - finalAddedFiles.size).coerceAtLeast(0),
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
            removedIds.forEach {
                thumbnailCache.invalidate(it)
                thumbnailLoader.evict(it)
            }
            val updated = current.copy(
                items = current.items.filterNot { it.sourceTreeUri == uriString },
                files = current.files.filterNot { it.sourceTreeUri == uriString },
                linkedFolders = current.linkedFolders.filterNot { it.uri == uriString },
                playlists = current.playlists.map { pl ->
                    pl.copy(itemIds = pl.itemIds.filterNot { it in removedIds })
                },
                cacheBytes = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun toggleFavorite(id: String) = withContext(Dispatchers.IO) {
        val devEntry = deviceIndex.queryById(id)
        if (devEntry?.externalPath != null) {
            val nextFav = deviceIndex.toggleFavoriteByPath(devEntry.externalPath)
            mutex.withLock {
                val cur = _state.value
                _state.value = cur.copy(
                    deviceMediaItems = cur.deviceMediaItems.map {
                        if (it.id == id) it.copy(favorite = nextFav) else it
                    }
                )
            }
        }
        mutex.withLock {
            val current = _state.value
            val hasLocal = current.items.any { it.id == id } || current.files.any { it.id == id }
            if (!hasLocal) return@withLock
            val updatedItems = current.items.map {
                if (it.id == id) it.copy(favorite = !it.favorite) else it
            }
            val updatedFiles = current.files.map {
                if (it.id == id) it.copy(favorite = !it.favorite) else it
            }
            val updated = current.copy(items = updatedItems, files = updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun recordOpened(id: String, durationMs: Long = 0L) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val devEntry = deviceIndex.queryById(id)
        if (devEntry?.externalPath != null) {
            deviceIndex.recordOpenedByPath(devEntry.externalPath, now)
            mutex.withLock {
                val cur = _state.value
                _state.value = cur.copy(
                    deviceMediaItems = cur.deviceMediaItems.map {
                        if (it.id == id) {
                            it.copy(
                                lastPlayedAt = now,
                                durationMs = if (durationMs > 0L) durationMs else it.durationMs
                            )
                        } else it
                    }
                )
            }
        }
        mutex.withLock {
            val current = _state.value
            val hasLocal = current.items.any { it.id == id } || current.files.any { it.id == id }
            if (!hasLocal) return@withLock
            val updatedItems = current.items.map {
                if (it.id == id) {
                    it.copy(
                        lastPlayedAt = now,
                        durationMs = if (durationMs > 0L) durationMs else it.durationMs
                    )
                } else {
                    it
                }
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
            val updated = current.copy(items = updatedItems, files = updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun saveResumePosition(
        id: String,
        positionMs: Long,
        force: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val clamped = positionMs.coerceAtLeast(0L)
        val devEntry = deviceIndex.queryById(id)
        if (devEntry?.externalPath != null) {
            if (devEntry.resumeMs != clamped && (force || clamped <= 0L || abs(devEntry.resumeMs - clamped) >= 1000L)) {
                deviceIndex.saveResumeByPath(devEntry.externalPath, clamped)
                mutex.withLock {
                    val cur = _state.value
                    _state.value = cur.copy(
                        deviceMediaItems = cur.deviceMediaItems.map {
                            if (it.id == id) it.copy(resumeMs = clamped) else it
                        }
                    )
                }
            }
        }
        mutex.withLock {
            val current = _state.value
            val existing = current.items.find { it.id == id } ?: return@withLock
            if (existing.resumeMs == clamped) return@withLock
            if (!force && clamped > 0L && abs(existing.resumeMs - clamped) < 1000L) return@withLock
            val updatedItems = current.items.map {
                if (it.id == id) it.copy(resumeMs = clamped) else it
            }
            val updatedFiles = current.files.map {
                if (it.id == id) it.copy(resumeMs = clamped) else it
            }
            val updated = current.copy(items = updatedItems, files = updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun savePdfReadingState(id: String, page: Int, bookmarks: List<Int>) = withContext(Dispatchers.IO) {
        val devEntry = deviceIndex.queryById(id)
        if (devEntry?.externalPath != null) {
            deviceIndex.savePdfStateByPath(devEntry.externalPath, page, bookmarks)
        }
        mutex.withLock {
            val current = _state.value
            if (current.files.none { it.id == id }) return@withLock
            val updatedFiles = current.files.map {
                if (it.id == id) it.copy(lastPdfPage = page.coerceAtLeast(0), pdfBookmarks = bookmarks.distinct().sorted()) else it
            }
            val updated = current.copy(files = updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun computeAndCacheSha256(fileId: String): String? = withContext(Dispatchers.IO) {
        val entry = mutex.withLock {
            _state.value.files.find { it.id == fileId }
        } ?: deviceIndex.queryById(fileId) ?: return@withContext null
        entry.contentHash?.takeIf { it.isNotBlank() }?.let { return@withContext it }

        val hash = try {
            storage.resolveLocalFile(entry)?.let { storage.computeSha256ForFile(it) }
                ?: storage.uriForEntry(entry)?.let { storage.computeSha256ForUri(it) }
        } catch (_: Exception) {
            null
        } ?: return@withContext null

        if (entry.externalPath != null) {
            deviceIndex.saveContentHashByPath(entry.externalPath, hash)
            return@withContext hash
        }

        mutex.withLock {
            val current = _state.value
            val updatedFiles = current.files.map {
                if (it.id == fileId) it.copy(contentHash = hash) else it
            }
            val updatedItems = current.items.map {
                if (it.id == fileId) it.copy(contentHash = hash) else it
            }
            val updated = current.copy(items = updatedItems, files = updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
        hash
    }

    suspend fun renameItem(id: String, newName: String) = withContext(Dispatchers.IO) {
        val devEntry = deviceIndex.queryById(id)
        if (devEntry != null && _state.value.files.none { it.id == id }) {
            renameDeviceEntry(devEntry, newName)
            return@withContext
        }
        mutex.withLock {
            val current = _state.value
            val targetFile = current.files.find { it.id == id }
            val targetItem = current.items.find { it.id == id }
            val currentName = targetFile?.name ?: targetItem?.name ?: return@withContext
            val targetFolderId = targetFile?.folderId ?: targetItem?.folderId ?: ROOT_FOLDER_ID

            val trimmed = newName.trim()
            if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..")) {
                throw IllegalArgumentException("Enter a valid file name.")
            }
            val ext = currentName.substringAfterLast('.', "")
            val resolvedName = if (ext.isNotEmpty() && !trimmed.lowercase(Locale.ROOT).endsWith(".${ext.lowercase(Locale.ROOT)}")) {
                "$trimmed.$ext"
            } else {
                trimmed
            }
            if (current.files.any { it.id != id && it.folderId == targetFolderId && it.name.equals(resolvedName, ignoreCase = true) } ||
                current.items.any { it.id != id && it.folderId == targetFolderId && it.name.equals(resolvedName, ignoreCase = true) }
            ) {
                throw IllegalArgumentException("A file with that name already exists in this folder.")
            }
            val now = System.currentTimeMillis()
            val updated = current.copy(
                items = current.items.map { if (it.id == id) it.copy(name = resolvedName) else it },
                files = current.files.map { if (it.id == id) it.copy(name = resolvedName, modifiedAt = now) else it }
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
            val updatedItems = current.items.map {
                if (it.folderId == id) it.copy(folderId = parentId) else it
            }
            val updatedFiles = current.files.map {
                if (it.folderId == id) it.copy(folderId = parentId) else it
            }
            val updated = current.copy(folders = remaining, items = updatedItems, files = updatedFiles)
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
            val occupied = current.files
                .filter { it.folderId == folderId && it.id !in ids }
                .map { it.name.lowercase(Locale.ROOT) }
                .toMutableSet()
            val renamedMap = HashMap<String, String>()
            for (entry in current.files) {
                if (entry.id in ids) {
                    val resolved = disambiguateFileName(entry.name, occupied)
                    occupied.add(resolved.lowercase(Locale.ROOT))
                    renamedMap[entry.id] = resolved
                }
            }
            val now = System.currentTimeMillis()
            val updatedFiles = current.files.map { entry ->
                if (entry.id in ids) {
                    entry.copy(
                        folderId = folderId,
                        name = renamedMap[entry.id] ?: entry.name,
                        modifiedAt = now
                    )
                } else {
                    entry
                }
            }
            val updatedItems = current.items.map { item ->
                if (item.id in ids) {
                    item.copy(
                        folderId = folderId,
                        name = renamedMap[item.id] ?: item.name
                    )
                } else {
                    item
                }
            }
            val updated = current.copy(items = updatedItems, files = updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun copyItems(ids: Set<String>, targetFolderId: String): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            if (current.folders.none { it.id == targetFolderId }) {
                throw IllegalArgumentException("Choose a folder that still exists.")
            }
            val occupied = current.files
                .filter { it.folderId == targetFolderId }
                .map { it.name.lowercase(Locale.ROOT) }
                .toMutableSet()
            val addedFiles = mutableListOf<FileEntry>()
            val addedItems = mutableListOf<MediaItem>()
            val now = System.currentTimeMillis()

            for (entry in current.files) {
                if (entry.id !in ids || entry.isLinkedExternal) continue
                val newId = newId("copy")
                val ext = entry.storedName.substringAfterLast('.', FileTypeRegistry.extensionOf(entry.name).ifBlank { "bin" })
                val newStored = "$newId.$ext"
                val sizeBytes = storage.copyEntryFile(entry, newStored)
                val newName = disambiguateFileName(entry.name, occupied)
                occupied.add(newName.lowercase(Locale.ROOT))
                val copiedEntry = entry.copy(
                    id = newId,
                    name = newName,
                    storedName = newStored,
                    sizeBytes = sizeBytes,
                    folderId = targetFolderId,
                    favorite = false,
                    resumeMs = 0L,
                    lastOpenedAt = null,
                    addedAt = now,
                    createdAt = now,
                    modifiedAt = now
                )
                addedFiles.add(copiedEntry)
                val sourceItem = current.items.find { it.id == entry.id }
                if (sourceItem != null) {
                    addedItems.add(
                        sourceItem.copy(
                            id = newId,
                            name = newName,
                            storedName = newStored,
                            sizeBytes = sizeBytes,
                            folderId = targetFolderId,
                            favorite = false,
                            resumeMs = 0L,
                            lastPlayedAt = null,
                            addedAt = now
                        )
                    )
                } else {
                    copiedEntry.toMediaItemOrNull()?.let { addedItems.add(it) }
                }
            }

            if (addedFiles.isNotEmpty()) {
                val updated = current.copy(
                    items = current.items + addedItems,
                    files = current.files + addedFiles
                )
                savePayload(updated)
                _state.value = updated
            }
            addedFiles.size
        }
    }

    suspend fun duplicateItem(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val sourceEntry = current.files.find { it.id == id }
            val sourceItem = current.items.find { it.id == id }
            if (sourceEntry == null && sourceItem == null) return@withContext
            val isLinked = sourceEntry?.isLinkedExternal ?: sourceItem?.isLinkedExternal ?: false
            if (isLinked) {
                throw IllegalStateException("External folder links cannot be duplicated here. Import as a local copy instead.")
            }
            val targetFolderId = sourceEntry?.folderId ?: sourceItem?.folderId ?: ROOT_FOLDER_ID
            val occupied = current.files
                .filter { it.folderId == targetFolderId }
                .map { it.name.lowercase(Locale.ROOT) }
                .toHashSet()
            val origName = sourceEntry?.name ?: sourceItem!!.name
            val origStored = sourceEntry?.storedName ?: sourceItem!!.storedName
            val newItemId = newId("copy")
            val ext = origStored.substringAfterLast('.', "media")
            val storedName = "$newItemId.$ext"
            val sizeBytes = if (sourceEntry != null) {
                storage.copyEntryFile(sourceEntry, storedName)
            } else {
                storage.copyMediaFile(origStored, storedName)
            }
            val resolvedName = disambiguateFileName(copyName(origName), occupied)
            val now = System.currentTimeMillis()
            val copyEntry = (sourceEntry ?: FileEntry.fromMediaItem(sourceItem!!)).copy(
                id = newItemId,
                name = resolvedName,
                storedName = storedName,
                sizeBytes = sizeBytes,
                favorite = false,
                resumeMs = 0L,
                lastOpenedAt = null,
                addedAt = now,
                createdAt = now,
                modifiedAt = now
            )
            val copyMedia = sourceItem?.copy(
                id = newItemId,
                name = resolvedName,
                storedName = storedName,
                sizeBytes = sizeBytes,
                favorite = false,
                resumeMs = 0L,
                lastPlayedAt = null,
                addedAt = now
            ) ?: copyEntry.toMediaItemOrNull()

            val updated = current.copy(
                items = if (copyMedia != null) current.items + copyMedia else current.items,
                files = current.files + copyEntry
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun deleteItems(ids: Set<String>) = withContext(Dispatchers.IO) {
        val devTargets = deviceIndex.queryByIds(ids).filter { it.externalPath != null }
        if (devTargets.isNotEmpty()) {
            deleteDeviceEntries(devTargets)
        }
        mutex.withLock {
            val current = _state.value
            val entriesToRemove = current.files.filter { it.id in ids }
            val extraItemsToRemove = current.items.filter { item -> item.id in ids && entriesToRemove.none { it.id == item.id } }
            if (entriesToRemove.isEmpty() && extraItemsToRemove.isEmpty()) return@withLock
            val now = System.currentTimeMillis()
            val addedRecycled = mutableListOf<RecycleBinEntry>()

            for (entry in entriesToRemove) {
                if (!entry.isLinkedExternal && entry.storedName.isNotBlank()) {
                    val recName = "${newId("rec")}_${entry.storedName}"
                    if (storage.moveEntryToRecycleBin(entry, recName)) {
                        addedRecycled.add(
                            RecycleBinEntry(
                                id = newId("bin"),
                                entry = entry,
                                recycledFileName = recName,
                                deletedAt = now,
                                originalFolderId = entry.folderId,
                                originalFolderPath = folderPathLabel(entry.folderId, current.folders)
                            )
                        )
                    }
                }
                thumbnailCache.invalidate(entry.id)
                thumbnailLoader.evict(entry.id)
            }
            for (item in extraItemsToRemove) {
                if (!item.isLinkedExternal) {
                    storage.deleteMediaFile(item.storedName)
                }
                thumbnailCache.invalidate(item.id)
                thumbnailLoader.evict(item.id)
            }

            val updatedPlaylists = current.playlists.map { pl ->
                pl.copy(itemIds = pl.itemIds.filterNot { it in ids })
            }
            val updated = current.copy(
                items = current.items.filterNot { it.id in ids },
                files = current.files.filterNot { it.id in ids },
                playlists = updatedPlaylists,
                recycleBin = current.recycleBin + addedRecycled,
                cacheBytes = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun restoreFromRecycleBin(recycleIds: Set<String>): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val toRestore = current.recycleBin.filter { it.id in recycleIds }
            if (toRestore.isEmpty()) return@withLock 0

            val validFolderIds = current.folders.map { it.id }.toHashSet()
            val occupiedByFolder = current.files
                .groupBy { it.folderId }
                .mapValues { (_, list) -> list.map { it.name.lowercase(Locale.ROOT) }.toMutableSet() }
                .toMutableMap()

            val restoredFiles = mutableListOf<FileEntry>()
            val restoredItems = mutableListOf<MediaItem>()
            val restoredRecIds = HashSet<String>()

            for (rec in toRestore) {
                val targetFolderId = if (rec.originalFolderId in validFolderIds) rec.originalFolderId else ROOT_FOLDER_ID
                val occupied = occupiedByFolder.getOrPut(targetFolderId) { mutableSetOf() }
                val resolvedName = disambiguateFileName(rec.entry.name, occupied)
                occupied.add(resolvedName.lowercase(Locale.ROOT))

                val targetStoredName = rec.entry.storedName.ifBlank {
                    val ext = FileTypeRegistry.extensionOf(rec.entry.name).ifBlank { "bin" }
                    "${rec.entry.id}.$ext"
                }
                val restoredSize = try {
                    storage.restoreEntryFromRecycleBin(rec, targetStoredName)
                } catch (_: Exception) {
                    continue
                }
                val restoredEntry = rec.entry.copy(
                    name = resolvedName,
                    storedName = targetStoredName,
                    folderId = targetFolderId,
                    sizeBytes = restoredSize
                )
                restoredFiles.add(restoredEntry)
                restoredEntry.toMediaItemOrNull()?.let { restoredItems.add(it) }
                restoredRecIds.add(rec.id)
            }

            if (restoredRecIds.isNotEmpty()) {
                val updated = current.copy(
                    items = current.items + restoredItems,
                    files = current.files + restoredFiles,
                    recycleBin = current.recycleBin.filterNot { it.id in restoredRecIds }
                )
                savePayload(updated)
                _state.value = updated
            }
            restoredRecIds.size
        }
    }

    suspend fun deleteFromRecycleBinPermanently(recycleIds: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val toDelete = current.recycleBin.filter { it.id in recycleIds }
            toDelete.forEach { storage.deleteRecycledFile(it.recycledFileName) }
            val updated = current.copy(
                recycleBin = current.recycleBin.filterNot { it.id in recycleIds }
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun emptyRecycleBin() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            current.recycleBin.forEach { storage.deleteRecycledFile(it.recycledFileName) }
            val updated = current.copy(recycleBin = emptyList())
            savePayload(updated)
            _state.value = updated
        }
    }

    fun collectScanCandidates(): List<ScannedFileCandidate> {
        val current = _state.value
        val libraryCandidates = current.files.map { entry ->
            ScannedFileCandidate(
                id = entry.id,
                name = entry.name,
                category = entry.category,
                mimeType = entry.mimeType,
                sizeBytes = entry.sizeBytes,
                modifiedAt = entry.modifiedAt.takeIf { it > 0L } ?: entry.addedAt,
                locationLabel = folderPathLabel(entry.folderId, current.folders),
                libraryFileId = entry.id,
                localFilePath = storage.resolveLocalFile(entry)?.absolutePath,
                externalUriString = entry.externalUri,
                isReadOnlyExternal = entry.isLinkedExternal
            )
        }
        val deviceCandidates = if (current.permissionStatus.isGranted) {
            deviceIndex.queryScanCandidates(limit = 10_000, offset = 0)
        } else {
            emptyList()
        }
        return (libraryCandidates + deviceCandidates)
            .distinctBy { it.localFilePath ?: it.id }
    }

    suspend fun saveDuplicateScanOutput(output: DuplicateScanOutput) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val updated = current.copy(
                hashCache = output.updatedHashCache,
                duplicateHistory = (listOf(output.historyEntry) + current.duplicateHistory).take(25)
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun extractArchiveIntoLibrary(
        archiveUri: Uri,
        targetFolderId: String = ROOT_FOLDER_ID,
        conflictStrategy: ArchiveConflictStrategy = ArchiveConflictStrategy.RENAME,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): ImportSummary = withContext(Dispatchers.IO) {
        val stagingDir = File(context.cacheDir, "extract_staging_${UUID.randomUUID().toString().take(8)}").apply {
            mkdirs()
        }
        try {
            val extractResult = archiveManager.extractZipToDirectory(
                uri = archiveUri,
                destDir = stagingDir,
                conflictStrategy = ArchiveConflictStrategy.RENAME,
                onProgress = onProgress
            )
            if (extractResult.extractedFiles.isEmpty()) {
                return@withContext ImportSummary(0, extractResult.skippedCount, emptyList())
            }
            val current = mutex.withLock { _state.value }
            val resolvedFolder = if (current.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
            val existingByName = current.files
                .filter { it.folderId == resolvedFolder }
                .associateBy { it.name.lowercase(Locale.ROOT) }
                .toMutableMap()

            val toRemoveIds = mutableSetOf<String>()
            val addedFiles = mutableListOf<FileEntry>()
            val addedItems = mutableListOf<MediaItem>()
            var skipped = 0
            val now = System.currentTimeMillis()

            for (extracted in extractResult.extractedFiles) {
                currentCoroutineContext().ensureActive()
                val rawName = extracted.name
                val existing = existingByName[rawName.lowercase(Locale.ROOT)]
                val finalName = when {
                    existing == null -> rawName
                    conflictStrategy == ArchiveConflictStrategy.SKIP -> {
                        skipped++
                        continue
                    }
                    conflictStrategy == ArchiveConflictStrategy.OVERWRITE -> {
                        toRemoveIds.add(existing.id)
                        rawName
                    }
                    else -> disambiguateFileName(rawName, existingByName.keys)
                }
                val typeInfo = FileTypeRegistry.classify(finalName)
                val kind = mediaKindForName(finalName)
                val id = newId(if (kind != null) "media" else "file")
                val ext = FileTypeRegistry.extensionOf(finalName).ifBlank { "bin" }
                val storedName = "$id.$ext"
                val stored = if (kind != null) {
                    storage.saveFromUri(Uri.fromFile(extracted), storedName)
                } else {
                    storage.saveLibraryFileFromUri(Uri.fromFile(extracted), storedName)
                }
                val entry = FileEntry(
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
                )
                existingByName[finalName.lowercase(Locale.ROOT)] = entry
                addedFiles.add(entry)
                if (kind != null) {
                    addedItems.add(
                        MediaItem(
                            id = id,
                            name = finalName,
                            storedName = storedName,
                            kind = kind,
                            sizeBytes = stored.sizeBytes,
                            durationMs = stored.metadata.durationMs,
                            folderId = resolvedFolder,
                            addedAt = now,
                            contentHash = stored.contentHash,
                            title = stored.metadata.title,
                            artist = stored.metadata.artist,
                            album = stored.metadata.album,
                            mimeType = stored.metadata.mimeType,
                            videoWidth = stored.metadata.videoWidth,
                            videoHeight = stored.metadata.videoHeight
                        )
                    )
                }
            }

            if (toRemoveIds.isNotEmpty()) {
                deleteItems(toRemoveIds)
            }
            if (addedFiles.isNotEmpty()) {
                mutex.withLock {
                    val latest = _state.value
                    val updated = latest.copy(
                        items = latest.items + addedItems,
                        files = latest.files + addedFiles
                    )
                    savePayload(updated)
                    _state.value = updated
                }
            }
            ImportSummary(importedCount = addedFiles.size, skippedDuplicates = skipped, issues = emptyList())
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    suspend fun createZipFromEntries(
        entryIds: Set<String>,
        archiveName: String,
        targetFolderId: String = ROOT_FOLDER_ID,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): FileEntry = withContext(Dispatchers.IO) {
        val current = mutex.withLock { _state.value }
        val resolvedFolder = if (current.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
        val selectedEntries = current.files.filter { it.id in entryIds }
        if (selectedEntries.isEmpty()) {
            throw IllegalArgumentException("Select at least one file to compress.")
        }
        val sources = selectedEntries.mapNotNull { entry ->
            val uri = storage.uriForEntry(entry) ?: return@mapNotNull null
            entry.name to uri
        }
        if (sources.isEmpty()) {
            throw IllegalStateException("Selected files could not be read.")
        }
        val baseTrimmed = archiveName.trim().ifBlank { "Archive" }
            .replace('/', '_').replace('\\', '_')
        val desiredName = if (baseTrimmed.lowercase(Locale.ROOT).endsWith(".zip")) baseTrimmed else "$baseTrimmed.zip"
        val occupied = current.files
            .filter { it.folderId == resolvedFolder }
            .map { it.name.lowercase(Locale.ROOT) }
            .toHashSet()
        val finalName = disambiguateFileName(desiredName, occupied)
        val id = newId("zip")
        val storedName = "$id.zip"
        val outFile = storage.libraryFileFor(storedName)
        val sizeBytes = archiveManager.createZipFromSources(sources, outFile, onProgress)
        val hash = storage.computeSha256ForFile(outFile)
        val now = System.currentTimeMillis()
        val zipEntry = FileEntry(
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
            contentHash = hash
        )
        mutex.withLock {
            val latest = _state.value
            val updated = latest.copy(files = latest.files + zipEntry)
            savePayload(updated)
            _state.value = updated
        }
        zipEntry
    }

    suspend fun listSafDirectory(treeUri: Uri, dirUri: Uri = treeUri): List<SafDocumentNode> = withContext(Dispatchers.IO) {
        val treeDoc = DocumentFile.fromTreeUri(context, treeUri)
        if (treeDoc == null || !treeDoc.exists() || !treeDoc.canRead()) {
            throw SecurityException("Folder access permission is unavailable or revoked.")
        }
        val targetDoc = if (dirUri == treeUri) {
            treeDoc
        } else {
            DocumentFile.fromTreeUri(context, dirUri) ?: treeDoc
        }
        if (!targetDoc.canRead()) {
            throw SecurityException("Cannot read selected external directory.")
        }
        targetDoc.listFiles()
            .mapNotNull { doc ->
                val docName = doc.name ?: return@mapNotNull null
                val mime = doc.type
                val category = if (doc.isDirectory) FileCategory.OTHER else FileTypeRegistry.classify(docName, mime).category
                SafDocumentNode(
                    uriString = doc.uri.toString(),
                    treeUriString = treeUri.toString(),
                    name = docName,
                    isDirectory = doc.isDirectory,
                    sizeBytes = if (doc.isDirectory) 0L else doc.length().coerceAtLeast(0L),
                    modifiedAt = doc.lastModified().coerceAtLeast(0L),
                    mimeType = mime,
                    category = category,
                    canWrite = doc.canWrite(),
                    canDelete = doc.canWrite()
                )
            }
            .sortedWith(compareBy<SafDocumentNode> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
    }

    suspend fun createSafSubfolder(parentUri: Uri, treeUri: Uri, name: String) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid folder name.")
        }
        val parentDoc = (if (parentUri == treeUri) DocumentFile.fromTreeUri(context, treeUri) else DocumentFile.fromTreeUri(context, parentUri))
            ?: throw SecurityException("Cannot access parent folder.")
        if (!parentDoc.canWrite()) {
            throw SecurityException("External folder is read-only.")
        }
        parentDoc.createDirectory(trimmed)
            ?: throw IllegalStateException("Could not create folder $trimmed.")
    }

    suspend fun renameSafDocument(docUri: Uri, newName: String) = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid name.")
        }
        val doc = DocumentFile.fromSingleUri(context, docUri)
            ?: throw SecurityException("Cannot access selected external document.")
        val renamed = doc.renameTo(trimmed)
        if (!renamed) {
            throw IllegalStateException("External storage provider rejected rename.")
        }
    }

    suspend fun deleteSafDocument(docUri: Uri) = withContext(Dispatchers.IO) {
        val deleted = try {
            DocumentsContract.deleteDocument(context.contentResolver, docUri)
        } catch (_: Exception) {
            DocumentFile.fromSingleUri(context, docUri)?.delete() ?: false
        }
        if (!deleted) {
            throw IllegalStateException("Could not delete item on external storage.")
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

    private suspend fun collectTreeMediaUris(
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
                collectTreeMediaUris(entry, depth + 1, counter, out)
            } else if (entry.isFile) {
                val name = entry.name ?: continue
                if (mediaKindForName(name) != null) {
                    out.add(entry.uri)
                }
            }
        }
    }

    private suspend fun collectTreeMediaDocs(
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
                collectTreeMediaDocs(entry, depth + 1, counter, out)
            } else if (entry.isFile) {
                val name = entry.name ?: continue
                if (mediaKindForName(name) != null) {
                    out.add(entry)
                }
            }
        }
    }

    private fun loadInternal(): LibraryState {
        val savedTheme = enumOrDefault(prefs.getString(THEME_KEY, null), ThemeMode.DARK)
        val userPrefs = loadUserPreferences()

        var migratedFromV1 = false
        var v1ItemsMeta: List<MediaItem> = emptyList()
        val payloadV2 = try {
            if (v2MetadataFile.exists()) {
                json.decodeFromString<PersistedLibraryPayloadV2>(v2MetadataFile.readText())
            } else if (metadataFile.exists()) {
                migratedFromV1 = true
                val v1 = json.decodeFromString<PersistedLibraryPayload>(metadataFile.readText())
                v1ItemsMeta = v1.items
                PersistedLibraryPayloadV2(
                    files = v1.items.map { FileEntry.fromMediaItem(it) },
                    folders = v1.folders,
                    playlists = v1.playlists,
                    linkedFolders = v1.linkedFolders
                )
            } else {
                PersistedLibraryPayloadV2()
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
            } else if (storage.hasEntryFile(entry)) {
                entry.copy(folderId = resolvedFolderId)
            } else {
                null
            }
        }

        val v1ById = v1ItemsMeta.associateBy { it.id }
        val verifiedItems = verifiedFiles.mapNotNull { entry ->
            val v1Meta = v1ById[entry.id]
            entry.toMediaItemOrNull()?.let { base ->
                if (v1Meta != null) {
                    base.copy(
                        title = v1Meta.title,
                        artist = v1Meta.artist,
                        album = v1Meta.album,
                        mimeType = v1Meta.mimeType,
                        videoWidth = v1Meta.videoWidth,
                        videoHeight = v1Meta.videoHeight
                    )
                } else {
                    base
                }
            }
        }

        val validItemIds = verifiedFiles.map { it.id }.toHashSet()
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
        val verifiedRecycle = payloadV2.recycleBin.filter {
            storage.recycleFileFor(it.recycledFileName).exists()
        }

        val wasGrantedBefore = prefs.getBoolean(PREF_PERM_GRANTED_BEFORE, false)
        val wasRequestedBefore = prefs.getBoolean(PREF_PERM_REQUESTED_BEFORE, false)
        val permStatus = StoragePermissionHelper.getPermissionStatus(
            context = context,
            wasPreviouslyGranted = wasGrantedBefore,
            wasPreviouslyRequested = wasRequestedBefore
        )
        if (permStatus.isGranted) {
            prefs.edit().putBoolean(PREF_PERM_GRANTED_BEFORE, true).apply()
        } else if (wasGrantedBefore) {
            deviceIndex.clearAllFiles()
        }
        val devStats = if (permStatus.isGranted) deviceIndex.queryStats() else DeviceStorageIndexStats()
        val devMedia = if (permStatus.isGranted) deviceIndex.queryMediaItems() else emptyList()
        val devRoots = if (permStatus.isGranted) deviceScanner.availableRoots().map { it.absolutePath } else emptyList()

        val state = LibraryState(
            ready = true,
            items = verifiedItems,
            files = verifiedFiles,
            folders = normalizedFolders,
            playlists = verifiedPlaylists,
            linkedFolders = verifiedLinked,
            recycleBin = verifiedRecycle,
            hashCache = payloadV2.hashCache,
            duplicateHistory = payloadV2.duplicateHistory,
            themeMode = savedTheme,
            preferences = userPrefs,
            cacheBytes = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes(),
            permissionStatus = permStatus,
            deviceScanState = DeviceScanState(
                totalIndexedFiles = devStats.totalFiles,
                totalIndexedBytes = devStats.totalBytes
            ),
            deviceStats = devStats,
            deviceMediaItems = devMedia,
            deviceStorageRoots = devRoots
        )
        if (migratedFromV1 || verifiedFiles.size != payloadV2.files.size || verifiedRecycle.size != payloadV2.recycleBin.size) {
            savePayload(state)
        }
        return state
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
            autoWatchStorageChanges = prefs.getBoolean(PREF_AUTO_WATCH_STORAGE, true),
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
            .putBoolean(PREF_AUTO_WATCH_STORAGE, userPrefs.autoWatchStorageChanges)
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

    private fun disambiguateFileName(name: String, occupiedLower: Set<String>): String {
        if (name.lowercase(Locale.ROOT) !in occupiedLower) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var suffix = 2
        while (true) {
            val candidate = "$base ($suffix)$ext"
            if (candidate.lowercase(Locale.ROOT) !in occupiedLower) return candidate
            suffix++
        }
    }

    private fun folderPathLabel(folderId: String, folders: List<LibraryFolder>): String {
        val byId = folders.associateBy { it.id }
        var current = byId[folderId] ?: return "Library"
        val chain = mutableListOf<String>()
        val visited = HashSet<String>()
        while (visited.add(current.id)) {
            chain.add(current.name)
            if (current.id == ROOT_FOLDER_ID) break
            current = byId[current.parentId ?: ROOT_FOLDER_ID] ?: break
        }
        return chain.reversed().joinToString(" / ").ifBlank { "Library" }
    }

    private fun savePayload(state: LibraryState) {
        try {
            val payload = PersistedLibraryPayloadV2(
                files = state.files,
                folders = state.folders.filter { it.id != ROOT_FOLDER_ID },
                playlists = state.playlists,
                linkedFolders = state.linkedFolders,
                recycleBin = state.recycleBin,
                hashCache = state.hashCache,
                duplicateHistory = state.duplicateHistory
            )
            val temp = File(context.filesDir, "$LIBRARY_V2_FILE_NAME.tmp")
            val bytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (v2MetadataFile.exists()) v2MetadataFile.delete()
            if (!temp.renameTo(v2MetadataFile)) {
                temp.copyTo(v2MetadataFile, overwrite = true)
                temp.delete()
            }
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
        private const val PREF_AUTO_WATCH_STORAGE = "pd_auto_watch_storage"
        private const val PREF_PERM_GRANTED_BEFORE = "pd_perm_granted_before"
        private const val PREF_PERM_REQUESTED_BEFORE = "pd_perm_requested_before"
        private const val PREF_SUB_SIZE = "pd_sub_size"
        private const val PREF_SUB_POSITION = "pd_sub_position"
        private const val PREF_SUB_STYLE = "pd_sub_style"
        private const val LIBRARY_FILE_NAME = "pd_player_library_v1.json"
        private const val LIBRARY_V2_FILE_NAME = "pd_player_library_v2.json"
        private const val MAX_FOLDER_DEPTH = 64
        private const val MAX_FOLDER_ENTRIES = 20_000
    }
}
