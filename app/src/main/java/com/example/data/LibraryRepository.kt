package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.model.ArchiveConflictStrategy
import com.example.model.ArchiveProgress
import com.example.model.CachedFileHash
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class LibraryState(
    val ready: Boolean = false,
    val items: List<MediaItem> = emptyList(),
    val files: List<FileEntry> = items.map { FileEntry.fromMediaItem(it) },
    val folders: List<LibraryFolder> = listOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library")),
    val playlists: List<SavedPlaylist> = emptyList(),
    val linkedFolders: List<LinkedFolder> = emptyList(),
    val recycleBin: List<RecycleBinEntry> = emptyList(),
    val hashCache: Map<String, CachedFileHash> = emptyMap(),
    val duplicateHistory: List<DuplicateScanHistoryEntry> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.DARK,
    val preferences: UserPreferences = UserPreferences(),
    val cacheBytes: Long = 0L
) {
    val totalStorageBytes: Long
        get() = files.filter { !it.isLinkedExternal }.sumOf { it.sizeBytes }

    val totalDisplayBytes: Long
        get() = files.sumOf { it.sizeBytes }

    val recentlyPlayed: List<MediaItem>
        get() = itemsFor(recentOnly = true)

    val recentlyAdded: List<MediaItem>
        get() = items.sortedByDescending { it.addedAt }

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

    fun itemsFor(
        kind: MediaKind? = null,
        folderId: String? = null,
        favoritesOnly: Boolean = false,
        recentOnly: Boolean = false
    ): List<MediaItem> {
        val filtered = items.filter { item ->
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
        recentOnly: Boolean = false
    ): List<FileEntry> {
        val filtered = files.filter { entry ->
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

class LibraryRepository(private val context: Context) {

    val storage = MediaStorage(context)
    val thumbnailCache = MediaThumbnailCache(context)
    val thumbnailLoader = ThumbnailLoader(context)
    val storageAnalyzer = StorageAnalyzer(context)
    val duplicateDetector = DuplicateDetector(storage)
    val archiveManager = ArchiveManager(context)
    val installedAppsRepo = InstalledAppsRepository(context)

    private val sourceProviders: List<MediaSourceProvider> = listOf(
        LocalMediaSourceProvider(storage),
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

    fun resolveFileUri(entry: FileEntry): Uri? = storage.uriForEntry(entry)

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
        val bytes = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
        mutex.withLock {
            _state.value = _state.value.copy(cacheBytes = bytes)
        }
    }

    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        val reclaimed = thumbnailCache.clearAll() + storage.cleanupTempFiles()
        thumbnailLoader.clearMemory()
        val remaining = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
        mutex.withLock {
            _state.value = _state.value.copy(cacheBytes = remaining)
        }
        reclaimed
    }

    suspend fun clearPlaybackHistory() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val clearedFiles = current.files.map { entry ->
                entry.copy(lastOpenedAt = null, resumeMs = 0L)
            }
            val updated = current.withFiles(clearedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun computeEntrySha256(entry: FileEntry): String? = withContext(Dispatchers.IO) {
        if (!entry.contentHash.isNullOrBlank()) return@withContext entry.contentHash
        val hash = resolveLocalFile(entry)?.let { storage.computeSha256ForFile(it) }
            ?: resolveFileUri(entry)?.let { storage.computeSha256ForUri(it) }
            ?: return@withContext null
        mutex.withLock {
            val current = _state.value
            val updatedFiles = current.files.map {
                if (it.id == entry.id) it.copy(contentHash = hash) else it
            }
            val modTime = entry.modifiedAt.takeIf { it > 0L } ?: entry.addedAt
            val updatedCache = current.hashCache + (
                entry.id to CachedFileHash(entry.sizeBytes, modTime, hash)
            )
            val updated = current.withFiles(updatedFiles).copy(hashCache = updatedCache)
            savePayload(updated)
            _state.value = updated
        }
        hash
    }

    suspend fun createTextFile(
        name: String,
        content: String,
        folderId: String = ROOT_FOLDER_ID
    ): FileEntry = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid file name.")
        }
        val finalName = if ('.' in trimmed && !trimmed.endsWith('.')) trimmed else "$trimmed.txt"
        val current = mutex.withLock { _state.value }
        val targetFolderId = if (current.folders.any { it.id == folderId }) folderId else ROOT_FOLDER_ID
        if (current.files.any { it.folderId == targetFolderId && it.name.equals(finalName, ignoreCase = true) }) {
            throw IllegalArgumentException("A file named \"$finalName\" already exists in this folder.")
        }
        val ext = FileTypeRegistry.extensionOf(finalName).ifBlank { "txt" }
        val id = newId("doc")
        val storedName = "$id.$ext"
        val result = storage.saveBytesToLibrary(content.toByteArray(Charsets.UTF_8), storedName)
        val typeInfo = FileTypeRegistry.classify(finalName)
        val now = System.currentTimeMillis()
        val entry = FileEntry(
            id = id,
            name = finalName,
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
        mutex.withLock {
            val latest = _state.value
            val resolvedFolder = if (latest.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
            val inserted = entry.copy(folderId = resolvedFolder)
            val updated = latest.withFiles(latest.files + inserted)
            savePayload(updated)
            _state.value = updated
            inserted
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
        val usedDestNames = current.files
            .filter { it.folderId == targetFolderId }
            .map { it.name.lowercase(Locale.ROOT) }
            .toMutableSet()
        val newEntries = mutableListOf<FileEntry>()
        val issues = mutableListOf<ImportIssue>()
        var skippedDuplicates = 0
        var cancelled = false

        try {
            for (uri in uris) {
                currentCoroutineContext().ensureActive()
                val (rawName, sizeHint) = storage.queryDisplayNameAndSize(uri)
                val typeInfo = FileTypeRegistry.classify(rawName, context.contentResolver.getType(uri))
                if (skipDuplicates && sizeHint > 0L && (rawName.lowercase(Locale.ROOT) to sizeHint) in existingNames) {
                    skippedDuplicates++
                    continue
                }
                val ext = typeInfo.extension.ifBlank { "bin" }
                val idPrefix = if (typeInfo.category == FileCategory.VIDEO || typeInfo.category == FileCategory.AUDIO) "media" else "file"
                val id = newId(idPrefix)
                val storedName = "$id.$ext"
                val isAv = typeInfo.category == FileCategory.VIDEO || typeInfo.category == FileCategory.AUDIO
                val targetDir = storage.dirForCategory(typeInfo.category)
                try {
                    val sourceMod = queryUriModifiedAt(uri)
                    val result = storage.saveFromUri(uri, storedName, targetDir = targetDir, extractMediaTags = isAv)
                    if (skipDuplicates && result.contentHash in existingHashes) {
                        storage.deleteMediaFile(storedName)
                        skippedDuplicates++
                        continue
                    }
                    existingHashes.add(result.contentHash)
                    existingNames.add(rawName.lowercase(Locale.ROOT) to result.sizeBytes)
                    val resolvedName = availableFileName(rawName, usedDestNames)
                    val now = System.currentTimeMillis()
                    val modAt = sourceMod ?: now
                    newEntries.add(
                        FileEntry(
                            id = id,
                            name = resolvedName,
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
                            modifiedAt = modAt,
                            contentHash = result.contentHash,
                            title = result.metadata.title,
                            artist = result.metadata.artist,
                            album = result.metadata.album,
                            videoWidth = result.metadata.videoWidth,
                            videoHeight = result.metadata.videoHeight
                        )
                    )
                } catch (ce: CancellationException) {
                    storage.deleteMediaFile(storedName)
                    throw ce
                } catch (e: Exception) {
                    storage.deleteMediaFile(storedName)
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
                val merged = newEntries.map { it.copy(folderId = resolvedFolder) }
                val updated = latest.withFiles(latest.files + merged)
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

        for (doc in scannedDocs) {
            currentCoroutineContext().ensureActive()
            val docUriStr = doc.uri.toString()
            if (docUriStr in existingUris) continue
            val docName = doc.name ?: continue
            val typeInfo = FileTypeRegistry.classify(docName, doc.type)
            val isAv = typeInfo.category == FileCategory.VIDEO || typeInfo.category == FileCategory.AUDIO
            val metadata = if (isAv) storage.extractMetadata(doc.uri) else ExtractedMediaMetadata()
            val now = System.currentTimeMillis()
            val docMod = doc.lastModified().takeIf { it > 0L } ?: now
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
                    createdAt = docMod,
                    modifiedAt = docMod,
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
            val now = System.currentTimeMillis()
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

            val updated = current.withFiles(current.files + finalAdded).copy(linkedFolders = updatedLinked)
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
            val updated = current.withFiles(current.files.filterNot { it.sourceTreeUri == uriString }).copy(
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
        mutex.withLock {
            val current = _state.value
            val updatedFiles = current.files.map {
                if (it.id == id) it.copy(favorite = !it.favorite) else it
            }
            val updated = current.withFiles(updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun recordOpened(id: String, durationMs: Long = 0L) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val now = System.currentTimeMillis()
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
            val updated = current.withFiles(updatedFiles)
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
            val existing = current.files.find { it.id == id } ?: return@withContext
            if (existing.resumeMs == clamped) return@withContext
            if (!force && clamped > 0L && abs(existing.resumeMs - clamped) < 1000L) return@withContext
            val updatedFiles = current.files.map {
                if (it.id == id) it.copy(resumeMs = clamped) else it
            }
            val updated = current.withFiles(updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun savePdfReadingState(
        entryId: String,
        page: Int,
        bookmarks: List<Int>
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val updatedFiles = current.files.map {
                if (it.id == entryId) it.copy(lastPdfPage = page, pdfBookmarks = bookmarks) else it
            }
            val updated = current.withFiles(updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun renameItem(id: String, newName: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val target = current.files.find { it.id == id } ?: return@withContext
            val trimmed = newName.trim()
            if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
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
            val typeInfo = FileTypeRegistry.classify(resolvedName, target.mimeType)
            val updatedFiles = current.files.map {
                if (it.id == id) {
                    it.copy(
                        name = resolvedName,
                        mimeType = typeInfo.mimeType,
                        modifiedAt = System.currentTimeMillis()
                    )
                } else {
                    it
                }
            }
            val updated = current.withFiles(updatedFiles)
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
            val usedInParent = current.files
                .filter { it.folderId == parentId }
                .map { it.name.lowercase(Locale.ROOT) }
                .toMutableSet()
            val updatedFiles = current.files.map { entry ->
                if (entry.folderId == id) {
                    val safeName = availableFileName(entry.name, usedInParent)
                    entry.copy(folderId = parentId, name = safeName)
                } else {
                    entry
                }
            }
            val updated = current.withFiles(updatedFiles).copy(folders = remaining)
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
            val usedNamesInDest = current.files
                .filter { it.folderId == folderId }
                .map { it.name.lowercase(Locale.ROOT) }
                .toMutableSet()

            val updatedFiles = current.files.map { entry ->
                if (entry.id in ids && entry.folderId != folderId) {
                    val safeName = availableFileName(entry.name, usedNamesInDest)
                    entry.copy(
                        folderId = folderId,
                        name = safeName,
                        modifiedAt = System.currentTimeMillis()
                    )
                } else {
                    entry
                }
            }
            val updated = current.withFiles(updatedFiles)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun copyItems(ids: Set<String>, folderId: String): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            if (current.folders.none { it.id == folderId }) {
                throw IllegalArgumentException("Choose a folder that still exists.")
            }
            val usedNamesInDest = current.files
                .filter { it.folderId == folderId }
                .map { it.name.lowercase(Locale.ROOT) }
                .toMutableSet()
            val addedCopies = mutableListOf<FileEntry>()
            val now = System.currentTimeMillis()

            for (source in current.files.filter { it.id in ids }) {
                if (source.isLinkedExternal) continue
                val newItemId = newId("copy")
                val ext = source.storedName.substringAfterLast('.', FileTypeRegistry.extensionOf(source.name).ifBlank { "bin" })
                val storedName = "$newItemId.$ext"
                val sizeBytes = storage.copyLocalEntryFile(source, storedName)
                val destName = availableFileName(source.name, usedNamesInDest)
                addedCopies.add(
                    source.copy(
                        id = newItemId,
                        name = destName,
                        storedName = storedName,
                        folderId = folderId,
                        sizeBytes = sizeBytes,
                        favorite = false,
                        resumeMs = 0L,
                        lastOpenedAt = null,
                        addedAt = now,
                        createdAt = now,
                        modifiedAt = now
                    )
                )
            }
            if (addedCopies.isNotEmpty()) {
                val updated = current.withFiles(current.files + addedCopies)
                savePayload(updated)
                _state.value = updated
            }
            addedCopies.size
        }
    }

    suspend fun duplicateItem(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val source = current.files.find { it.id == id } ?: return@withContext
            if (source.isLinkedExternal) {
                throw IllegalStateException("External folder links cannot be duplicated here. Import as a local copy instead.")
            }
            val usedInFolder = current.files
                .filter { it.folderId == source.folderId }
                .map { it.name.lowercase(Locale.ROOT) }
                .toMutableSet()
            val newItemId = newId("copy")
            val ext = source.storedName.substringAfterLast('.', "bin")
            val storedName = "$newItemId.$ext"
            val sizeBytes = storage.copyLocalEntryFile(source, storedName)
            val now = System.currentTimeMillis()
            val copyEntry = source.copy(
                id = newItemId,
                name = availableFileName(copyName(source.name), usedInFolder),
                storedName = storedName,
                sizeBytes = sizeBytes,
                favorite = false,
                resumeMs = 0L,
                lastOpenedAt = null,
                addedAt = now,
                createdAt = now,
                modifiedAt = now
            )
            val updated = current.withFiles(current.files + copyEntry)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun deleteItems(ids: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val toRemove = current.files.filter { it.id in ids }
            val newRecycleEntries = mutableListOf<RecycleBinEntry>()
            val now = System.currentTimeMillis()

            for (entry in toRemove) {
                if (!entry.isLinkedExternal) {
                    val recId = newId("rec")
                    val ext = entry.storedName.substringAfterLast('.', FileTypeRegistry.extensionOf(entry.name).ifBlank { "bin" })
                    val recycledName = "$recId.$ext"
                    val folderPathLabel = current.folderPath(entry.folderId)
                        .joinToString(" / ") { it.name }
                        .ifBlank { "Library" }
                    if (storage.moveToRecycleBin(entry, recycledName)) {
                        newRecycleEntries.add(
                            RecycleBinEntry(
                                id = recId,
                                entry = entry,
                                recycledFileName = recycledName,
                                deletedAt = now,
                                originalFolderId = entry.folderId,
                                originalFolderPath = folderPathLabel
                            )
                        )
                    } else {
                        storage.deleteMediaFile(entry.storedName)
                    }
                }
                thumbnailCache.invalidate(entry.id)
                thumbnailLoader.evict(entry.id)
            }

            val updatedPlaylists = current.playlists.map { pl ->
                pl.copy(itemIds = pl.itemIds.filterNot { it in ids })
            }
            val updated = current.withFiles(current.files.filterNot { it.id in ids }).copy(
                playlists = updatedPlaylists,
                recycleBin = newRecycleEntries + current.recycleBin,
                hashCache = current.hashCache - ids,
                cacheBytes = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun restoreFromRecycleBin(recycleIds: Set<String>): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val validFolderIds = current.folders.map { it.id }.toSet()
            val namesByFolder = mutableMapOf<String, MutableSet<String>>()
            for (file in current.files) {
                namesByFolder.getOrPut(file.folderId) { HashSet() }.add(file.name.lowercase(Locale.ROOT))
            }

            val restoredFiles = mutableListOf<FileEntry>()
            val restoredRecIds = mutableSetOf<String>()

            for (rec in current.recycleBin.filter { it.id in recycleIds }) {
                val targetFolderId = if (rec.originalFolderId in validFolderIds) rec.originalFolderId else ROOT_FOLDER_ID
                val usedNames = namesByFolder.getOrPut(targetFolderId) { HashSet() }
                val safeName = availableFileName(rec.entry.name, usedNames)
                val restoredEntry = rec.entry.copy(
                    folderId = targetFolderId,
                    name = safeName,
                    modifiedAt = System.currentTimeMillis()
                )
                if (storage.restoreFromRecycleBin(rec.recycledFileName, restoredEntry)) {
                    restoredFiles.add(restoredEntry)
                    restoredRecIds.add(rec.id)
                }
            }

            if (restoredFiles.isNotEmpty()) {
                val updated = current.withFiles(current.files + restoredFiles).copy(
                    recycleBin = current.recycleBin.filterNot { it.id in restoredRecIds }
                )
                savePayload(updated)
                _state.value = updated
            }
            restoredFiles.size
        }
    }

    suspend fun permanentlyDeleteFromRecycleBin(recycleIds: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            for (rec in current.recycleBin.filter { it.id in recycleIds }) {
                storage.deleteRecycledFile(rec.recycledFileName)
            }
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
            for (rec in current.recycleBin) {
                storage.deleteRecycledFile(rec.recycledFileName)
            }
            val updated = current.copy(recycleBin = emptyList())
            savePayload(updated)
            _state.value = updated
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

    suspend fun collectScanCandidates(): List<ScannedFileCandidate> {
        val current = mutex.withLock { _state.value }
        return current.files.map { entry ->
            val pathLabel = if (entry.isLinkedExternal) {
                val linkedName = current.linkedFolders.find { it.uri == entry.sourceTreeUri }?.displayName ?: "SAF"
                "Linked ($linkedName)"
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
    }

    suspend fun saveDuplicateScanOutput(output: DuplicateScanOutput) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val updatedHistory = (listOf(output.historyEntry) + current.duplicateHistory).take(30)
            val updated = current.copy(
                hashCache = output.updatedHashCache,
                duplicateHistory = updatedHistory
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun createZipFromEntries(
        entryIds: Set<String>,
        archiveName: String,
        targetFolderId: String = ROOT_FOLDER_ID,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): FileEntry = withContext(Dispatchers.IO) {
        val trimmed = archiveName.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid archive name.")
        }
        val rawZipName = if (trimmed.lowercase(Locale.ROOT).endsWith(".zip")) trimmed else "$trimmed.zip"
        val current = mutex.withLock { _state.value }
        val resolvedFolder = if (current.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
        val selected = current.files.filter { it.id in entryIds }
        if (selected.isEmpty()) {
            throw IllegalArgumentException("Select at least one file to compress.")
        }
        val sources = selected.mapNotNull { entry ->
            val uri = resolveFileUri(entry) ?: return@mapNotNull null
            entry.name to uri
        }
        if (sources.isEmpty()) {
            throw IllegalStateException("Selected files could not be read.")
        }

        val usedNames = current.files
            .filter { it.folderId == resolvedFolder }
            .map { it.name.lowercase(Locale.ROOT) }
            .toMutableSet()
        val finalName = availableFileName(rawZipName, usedNames)
        val zipId = newId("zip")
        val storedName = "$zipId.zip"
        val outFile = storage.libraryFileFor(storedName)

        val sizeBytes = archiveManager.createZipFromSources(sources, outFile, onProgress)
        val hash = storage.computeSha256ForFile(outFile)
        val now = System.currentTimeMillis()
        val zipEntry = FileEntry(
            id = zipId,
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
            val destFolder = if (latest.folders.any { it.id == resolvedFolder }) resolvedFolder else ROOT_FOLDER_ID
            val inserted = zipEntry.copy(folderId = destFolder)
            val updated = latest.withFiles(latest.files + inserted)
            savePayload(updated)
            _state.value = updated
            inserted
        }
    }

    suspend fun extractArchiveIntoLibrary(
        archiveUri: Uri,
        targetFolderId: String = ROOT_FOLDER_ID,
        conflictStrategy: ArchiveConflictStrategy = ArchiveConflictStrategy.RENAME,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): ImportSummary = withContext(Dispatchers.IO) {
        val stagingDir = File(context.cacheDir, "zip_extract_${UUID.randomUUID().toString().take(8)}").apply {
            mkdirs()
        }
        try {
            val extractRes = archiveManager.extractZipToDirectory(
                uri = archiveUri,
                destDir = stagingDir,
                conflictStrategy = ArchiveConflictStrategy.RENAME,
                onProgress = onProgress
            )
            val current = mutex.withLock { _state.value }
            val resolvedFolder = if (current.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
            val existingInDest = current.files
                .filter { it.folderId == resolvedFolder }
                .associateBy { it.name.lowercase(Locale.ROOT) }
                .toMutableMap()

            val toRemoveIds = mutableSetOf<String>()
            val importedEntries = mutableListOf<FileEntry>()
            val issues = mutableListOf<ImportIssue>()
            var skipped = 0

            for (extracted in extractRes.extractedFiles) {
                currentCoroutineContext().ensureActive()
                val rawName = extracted.name
                val lower = rawName.lowercase(Locale.ROOT)
                val conflict = existingInDest[lower]
                var chosenName = rawName

                if (conflict != null) {
                    when (conflictStrategy) {
                        ArchiveConflictStrategy.SKIP -> {
                            skipped++
                            continue
                        }
                        ArchiveConflictStrategy.OVERWRITE -> {
                            toRemoveIds.add(conflict.id)
                        }
                        ArchiveConflictStrategy.RENAME -> {
                            val used = existingInDest.keys.toMutableSet()
                            chosenName = availableFileName(rawName, used)
                        }
                    }
                }

                val typeInfo = FileTypeRegistry.classify(chosenName)
                val isAv = typeInfo.category == FileCategory.VIDEO || typeInfo.category == FileCategory.AUDIO
                val id = newId(if (isAv) "media" else "file")
                val ext = typeInfo.extension.ifBlank { "bin" }
                val storedName = "$id.$ext"
                val destDir = storage.dirForCategory(typeInfo.category)
                try {
                    val stored = storage.saveFromUri(
                        Uri.fromFile(extracted),
                        storedName,
                        targetDir = destDir,
                        extractMediaTags = isAv
                    )
                    val now = System.currentTimeMillis()
                    val entry = FileEntry(
                        id = id,
                        name = chosenName,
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
                    existingInDest[chosenName.lowercase(Locale.ROOT)] = entry
                    importedEntries.add(entry)
                } catch (e: Exception) {
                    storage.deleteMediaFile(storedName)
                    issues.add(ImportIssue(rawName, e.message ?: "Failed to import extracted file."))
                }
            }

            if (toRemoveIds.isNotEmpty()) {
                deleteItems(toRemoveIds)
            }
            if (importedEntries.isNotEmpty()) {
                mutex.withLock {
                    val latest = _state.value
                    val destFolder = if (latest.folders.any { it.id == resolvedFolder }) resolvedFolder else ROOT_FOLDER_ID
                    val merged = importedEntries.map { it.copy(folderId = destFolder) }
                    val updated = latest.withFiles(latest.files + merged)
                    savePayload(updated)
                    _state.value = updated
                }
            }
            ImportSummary(
                importedCount = importedEntries.size,
                skippedDuplicates = skipped,
                issues = issues
            )
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    suspend fun listSafDirectory(treeUri: Uri, dirUri: Uri = treeUri): List<SafDocumentNode> = withContext(Dispatchers.IO) {
        val dirDoc = if (dirUri == treeUri) {
            DocumentFile.fromTreeUri(context, treeUri)
        } else {
            val docId = DocumentsContract.getDocumentId(dirUri)
            DocumentFile.fromTreeUri(context, DocumentsContract.buildDocumentUriUsingTree(treeUri, docId))
                ?: DocumentFile.fromSingleUri(context, dirUri)
        }
        if (dirDoc == null || !dirDoc.exists() || !dirDoc.canRead()) {
            throw SecurityException("External folder permission is missing or has been revoked.")
        }
        val treeStr = treeUri.toString()
        dirDoc.listFiles().mapNotNull { child ->
            val name = child.name ?: return@mapNotNull null
            val isDir = child.isDirectory
            val info = FileTypeRegistry.classify(name, child.type)
            SafDocumentNode(
                uriString = child.uri.toString(),
                treeUriString = treeStr,
                name = name,
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else child.length().coerceAtLeast(0L),
                modifiedAt = child.lastModified(),
                mimeType = child.type ?: info.mimeType,
                category = info.category,
                canWrite = child.canWrite(),
                canDelete = child.canWrite()
            )
        }.sortedWith(compareBy<SafDocumentNode> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
    }

    suspend fun createSafSubfolder(parentUri: Uri, treeUri: Uri, name: String) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid folder name.")
        }
        val parentDoc = if (parentUri == treeUri) {
            DocumentFile.fromTreeUri(context, treeUri)
        } else {
            val docId = DocumentsContract.getDocumentId(parentUri)
            DocumentFile.fromTreeUri(context, DocumentsContract.buildDocumentUriUsingTree(treeUri, docId))
        }
        if (parentDoc == null || !parentDoc.canWrite()) {
            throw SecurityException("This external folder is read-only or permission was revoked.")
        }
        parentDoc.createDirectory(trimmed)
            ?: throw IllegalStateException("Storage provider rejected creating \"$trimmed\".")
    }

    suspend fun renameSafDocument(docUri: Uri, newName: String) = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid name.")
        }
        val doc = DocumentFile.fromSingleUri(context, docUri)
            ?: throw IllegalStateException("External item not found.")
        if (!doc.renameTo(trimmed)) {
            throw IllegalStateException("Storage provider could not rename this item.")
        }
    }

    suspend fun deleteSafDocument(docUri: Uri) = withContext(Dispatchers.IO) {
        val doc = DocumentFile.fromSingleUri(context, docUri)
            ?: throw IllegalStateException("External item not found.")
        if (!doc.delete()) {
            throw IllegalStateException("Storage provider could not delete this item.")
        }
    }

    private fun queryUriModifiedAt(uri: Uri): Long? {
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            return File(path).lastModified().takeIf { it > 0L }
        }
        return try {
            DocumentFile.fromSingleUri(context, uri)?.lastModified()?.takeIf { it > 0L }
        } catch (_: Exception) {
            null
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
            } else if (entry.isFile && entry.name != null) {
                out.add(entry.uri)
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
            } else if (entry.isFile && entry.name != null) {
                out.add(entry)
            }
        }
    }

    private fun loadInternal(): LibraryState {
        val savedTheme = enumOrDefault(prefs.getString(THEME_KEY, null), ThemeMode.DARK)
        val userPrefs = loadUserPreferences()

        var migratedFromV1 = false
        val payload = if (metadataFileV2.exists()) {
            try {
                json.decodeFromString<PersistedLibraryPayloadV2>(metadataFileV2.readText())
            } catch (_: Exception) {
                PersistedLibraryPayloadV2()
            }
        } else if (metadataFileV1.exists()) {
            migratedFromV1 = true
            try {
                val v1 = json.decodeFromString<PersistedLibraryPayload>(metadataFileV1.readText())
                PersistedLibraryPayloadV2(
                    files = v1.items.map { FileEntry.fromMediaItem(it) },
                    folders = v1.folders,
                    playlists = v1.playlists,
                    linkedFolders = v1.linkedFolders
                )
            } catch (_: Exception) {
                PersistedLibraryPayloadV2()
            }
        } else {
            PersistedLibraryPayloadV2()
        }

        val normalizedFolders = normalizeFolderParents(
            listOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library")) +
                payload.folders.filter { it.id != ROOT_FOLDER_ID }
        )
        val validFolderIds = normalizedFolders.map { it.id }.toHashSet()

        val verifiedFiles = payload.files.mapNotNull { entry ->
            val resolvedFolderId = if (entry.folderId in validFolderIds) entry.folderId else ROOT_FOLDER_ID
            if (entry.isLinkedExternal) {
                entry.copy(folderId = resolvedFolderId)
            } else if (storage.resolveLocalFile(entry) != null) {
                entry.copy(folderId = resolvedFolderId)
            } else {
                null
            }
        }

        val verifiedItems = verifiedFiles.mapNotNull { it.toMediaItemOrNull() }
        val validFileIds = verifiedFiles.map { it.id }.toHashSet()
        val verifiedPlaylists = payload.playlists.map { pl ->
            pl.copy(itemIds = pl.itemIds.filter { it in validFileIds })
        }

        val verifiedRecycle = payload.recycleBin.filter { rec ->
            storage.recycleFileFor(rec.recycledFileName).exists()
        }

        val persistedUris = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toHashSet()
        val verifiedLinked = payload.linkedFolders.map { linked ->
            linked.copy(permissionLost = linked.uri !in persistedUris)
        }

        val state = LibraryState(
            ready = true,
            items = verifiedItems,
            files = verifiedFiles,
            folders = normalizedFolders,
            playlists = verifiedPlaylists,
            linkedFolders = verifiedLinked,
            recycleBin = verifiedRecycle,
            hashCache = payload.hashCache,
            duplicateHistory = payload.duplicateHistory,
            themeMode = savedTheme,
            preferences = userPrefs,
            cacheBytes = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
        )
        if (migratedFromV1 ||
            verifiedFiles.size != payload.files.size ||
            verifiedRecycle.size != payload.recycleBin.size
        ) {
            savePayload(state)
        }
        return state
    }

    private fun LibraryState.withFiles(newFiles: List<FileEntry>): LibraryState {
        return copy(
            files = newFiles,
            items = newFiles.mapNotNull { it.toMediaItemOrNull() }
        )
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

    private fun availableFileName(name: String, usedLower: MutableSet<String>): String {
        if (name.lowercase(Locale.ROOT) !in usedLower) {
            usedLower.add(name.lowercase(Locale.ROOT))
            return name
        }
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var suffix = 2
        while (true) {
            val candidate = "$base ($suffix)$ext"
            if (candidate.lowercase(Locale.ROOT) !in usedLower) {
                usedLower.add(candidate.lowercase(Locale.ROOT))
                return candidate
            }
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
            val payload = PersistedLibraryPayloadV2(
                files = state.files,
                folders = state.folders.filter { it.id != ROOT_FOLDER_ID },
                playlists = state.playlists,
                linkedFolders = state.linkedFolders,
                recycleBin = state.recycleBin,
                hashCache = state.hashCache,
                duplicateHistory = state.duplicateHistory
            )
            val temp = File(context.filesDir, "$LIBRARY_FILE_NAME_V2.tmp")
            temp.writeText(json.encodeToString(payload))
            if (metadataFileV2.exists()) metadataFileV2.delete()
            if (!temp.renameTo(metadataFileV2)) {
                temp.copyTo(metadataFileV2, overwrite = true)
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
        private const val PREF_SUB_SIZE = "pd_sub_size"
        private const val PREF_SUB_POSITION = "pd_sub_position"
        private const val PREF_SUB_STYLE = "pd_sub_style"
        private const val LIBRARY_FILE_NAME_V1 = "pd_player_library_v1.json"
        private const val LIBRARY_FILE_NAME_V2 = "pd_player_library_v2.json"
        private const val MAX_FOLDER_DEPTH = 64
        private const val MAX_FOLDER_ENTRIES = 20_000
    }
}
