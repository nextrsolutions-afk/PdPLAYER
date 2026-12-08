package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.model.FileLayoutMode
import com.example.model.ImportIssue
import com.example.model.ImportSummary
import com.example.model.LibraryFolder
import com.example.model.LinkedFolder
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.MediaSort
import com.example.model.PersistedLibraryPayload
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SavedPlaylist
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
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class LibraryState(
    val ready: Boolean = false,
    val items: List<MediaItem> = emptyList(),
    val folders: List<LibraryFolder> = listOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library")),
    val playlists: List<SavedPlaylist> = emptyList(),
    val linkedFolders: List<LinkedFolder> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.DARK,
    val preferences: UserPreferences = UserPreferences(),
    val cacheBytes: Long = 0L
) {
    val totalStorageBytes: Long
        get() = items.filter { !it.isLinkedExternal }.sumOf { it.sizeBytes }

    val totalDisplayBytes: Long
        get() = items.sumOf { it.sizeBytes }

    val recentlyPlayed: List<MediaItem>
        get() = itemsFor(recentOnly = true)

    val recentlyAdded: List<MediaItem>
        get() = items.sortedByDescending { it.addedAt }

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
}

class LibraryRepository(private val context: Context) {

    private val storage = MediaStorage(context)
    val thumbnailCache = MediaThumbnailCache(context)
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
    private val metadataFile: File
        get() = File(context.filesDir, LIBRARY_FILE_NAME)

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    fun resolvePlayableUri(item: MediaItem): Uri? {
        val provider = sourceProviders.firstOrNull { it.owns(item) }
        return provider?.resolveUri(item) ?: storage.uriForItem(item)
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
        val reclaimed = thumbnailCache.clearAll() + storage.cleanupTempFiles()
        val remaining = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
        mutex.withLock {
            _state.value = _state.value.copy(cacheBytes = remaining)
        }
        reclaimed
    }

    suspend fun clearPlaybackHistory() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val cleared = current.items.map { item ->
                item.copy(lastPlayedAt = null, resumeMs = 0L)
            }
            val updated = current.copy(items = cleared)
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
        val existingHashes = current.items.mapNotNull { it.contentHash }.toMutableSet()
        val existingNames = current.items.map { it.name.lowercase(Locale.ROOT) to it.sizeBytes }.toMutableSet()
        val newItems = mutableListOf<MediaItem>()
        val issues = mutableListOf<ImportIssue>()
        var skippedDuplicates = 0
        var cancelled = false

        try {
            for (uri in uris) {
                currentCoroutineContext().ensureActive()
                val (name, sizeHint) = storage.queryDisplayNameAndSize(uri)
                val kind = mediaKindForName(name)
                if (kind == null) {
                    issues.add(ImportIssue(name, "This file type is not supported by the library."))
                    continue
                }
                if (skipDuplicates && sizeHint > 0L && (name.lowercase(Locale.ROOT) to sizeHint) in existingNames) {
                    skippedDuplicates++
                    continue
                }
                val ext = name.substringAfterLast('.', "media").lowercase(Locale.ROOT)
                val id = newId("media")
                val storedName = "$id.$ext"
                try {
                    val result = storage.saveFromUri(uri, storedName)
                    if (skipDuplicates && result.contentHash in existingHashes) {
                        storage.deleteMediaFile(storedName)
                        skippedDuplicates++
                        continue
                    }
                    existingHashes.add(result.contentHash)
                    existingNames.add(name.lowercase(Locale.ROOT) to result.sizeBytes)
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
                            addedAt = System.currentTimeMillis(),
                            contentHash = result.contentHash,
                            title = result.metadata.title,
                            artist = result.metadata.artist,
                            album = result.metadata.album,
                            mimeType = result.metadata.mimeType,
                            videoWidth = result.metadata.videoWidth,
                            videoHeight = result.metadata.videoHeight
                        )
                    )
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

        if (newItems.isNotEmpty()) {
            mutex.withLock {
                val latest = _state.value
                val resolvedFolder = if (latest.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
                val merged = newItems.map { it.copy(folderId = resolvedFolder) }
                val updated = latest.copy(items = latest.items + merged)
                savePayload(updated)
                _state.value = updated
            }
        }

        ImportSummary(
            importedCount = newItems.size,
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

        for (doc in scannedDocs) {
            currentCoroutineContext().ensureActive()
            val docUriStr = doc.uri.toString()
            if (docUriStr in existingUris) continue
            val docName = doc.name ?: continue
            val kind = mediaKindForName(docName) ?: continue
            val metadata = storage.extractMetadata(doc.uri)
            addedItems.add(
                MediaItem(
                    id = newId("ext"),
                    name = docName,
                    storedName = "",
                    kind = kind,
                    sizeBytes = doc.length().coerceAtLeast(0L),
                    durationMs = metadata.durationMs,
                    folderId = targetFolderId,
                    favorite = false,
                    resumeMs = 0L,
                    addedAt = System.currentTimeMillis(),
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

            val finalAdded = addedItems.map { it.copy(folderId = resolvedFolderId) }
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

            val updated = current.copy(
                items = current.items + finalAdded,
                linkedFolders = updatedLinked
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
            val removedIds = current.items.filter { it.sourceTreeUri == uriString }.map { it.id }.toSet()
            removedIds.forEach { thumbnailCache.invalidate(it) }
            val updated = current.copy(
                items = current.items.filterNot { it.sourceTreeUri == uriString },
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
            val updatedItems = current.items.map {
                if (it.id == id) it.copy(favorite = !it.favorite) else it
            }
            val updated = current.copy(items = updatedItems)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun recordOpened(id: String, durationMs: Long = 0L) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val updatedItems = current.items.map {
                if (it.id == id) {
                    it.copy(
                        lastPlayedAt = System.currentTimeMillis(),
                        durationMs = if (durationMs > 0L) durationMs else it.durationMs
                    )
                } else {
                    it
                }
            }
            val updated = current.copy(items = updatedItems)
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
            val existing = current.items.find { it.id == id } ?: return@withContext
            if (existing.resumeMs == clamped) return@withContext
            if (!force && clamped > 0L && abs(existing.resumeMs - clamped) < 1000L) return@withContext
            val updatedItems = current.items.map {
                if (it.id == id) it.copy(resumeMs = clamped) else it
            }
            val updated = current.copy(items = updatedItems)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun renameItem(id: String, newName: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val target = current.items.find { it.id == id } ?: return@withContext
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
            if (current.items.any { it.id != id && it.name.equals(resolvedName, ignoreCase = true) }) {
                throw IllegalArgumentException("A file with that name already exists in the library.")
            }
            val updated = current.copy(
                items = current.items.map { if (it.id == id) it.copy(name = resolvedName) else it }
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
            val updated = current.copy(folders = remaining, items = updatedItems)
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
            val updated = current.copy(
                items = current.items.map { if (it.id in ids) it.copy(folderId = folderId) else it }
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun duplicateItem(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val source = current.items.find { it.id == id } ?: return@withContext
            if (source.isLinkedExternal) {
                throw IllegalStateException("External folder links cannot be duplicated here. Import as a local copy instead.")
            }
            val newItemId = newId("copy")
            val ext = source.storedName.substringAfterLast('.', "media")
            val storedName = "$newItemId.$ext"
            val sizeBytes = storage.copyMediaFile(source.storedName, storedName)
            val copyItem = source.copy(
                id = newItemId,
                name = copyName(source.name),
                storedName = storedName,
                sizeBytes = sizeBytes,
                favorite = false,
                resumeMs = 0L,
                lastPlayedAt = null,
                addedAt = System.currentTimeMillis()
            )
            val updated = current.copy(items = current.items + copyItem)
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun deleteItems(ids: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val toRemove = current.items.filter { it.id in ids }
            for (item in toRemove) {
                if (!item.isLinkedExternal) {
                    storage.deleteMediaFile(item.storedName)
                }
                thumbnailCache.invalidate(item.id)
            }
            val updatedPlaylists = current.playlists.map { pl ->
                pl.copy(itemIds = pl.itemIds.filterNot { it in ids })
            }
            val updated = current.copy(
                items = current.items.filterNot { it.id in ids },
                playlists = updatedPlaylists,
                cacheBytes = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
            )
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

        val payload = try {
            if (metadataFile.exists()) {
                json.decodeFromString<PersistedLibraryPayload>(metadataFile.readText())
            } else {
                PersistedLibraryPayload()
            }
        } catch (_: Exception) {
            PersistedLibraryPayload()
        }

        val normalizedFolders = normalizeFolderParents(
            listOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library")) +
                payload.folders.filter { it.id != ROOT_FOLDER_ID }
        )
        val validFolderIds = normalizedFolders.map { it.id }.toHashSet()

        val verifiedItems = payload.items.mapNotNull { item ->
            val resolvedFolderId = if (item.folderId in validFolderIds) item.folderId else ROOT_FOLDER_ID
            if (item.isLinkedExternal) {
                item.copy(folderId = resolvedFolderId)
            } else if (storage.hasMediaFile(item.storedName)) {
                item.copy(folderId = resolvedFolderId)
            } else {
                null
            }
        }

        val validItemIds = verifiedItems.map { it.id }.toHashSet()
        val verifiedPlaylists = payload.playlists.map { pl ->
            pl.copy(itemIds = pl.itemIds.filter { it in validItemIds })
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
            folders = normalizedFolders,
            playlists = verifiedPlaylists,
            linkedFolders = verifiedLinked,
            themeMode = savedTheme,
            preferences = userPrefs,
            cacheBytes = thumbnailCache.cacheSizeBytes() + storage.tempFilesSizeBytes()
        )
        if (verifiedItems.size != payload.items.size) {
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
            val payload = PersistedLibraryPayload(
                items = state.items,
                folders = state.folders.filter { it.id != ROOT_FOLDER_ID },
                playlists = state.playlists,
                linkedFolders = state.linkedFolders
            )
            val temp = File(context.filesDir, "$LIBRARY_FILE_NAME.tmp")
            temp.writeText(json.encodeToString(payload))
            if (metadataFile.exists()) metadataFile.delete()
            if (!temp.renameTo(metadataFile)) {
                temp.copyTo(metadataFile, overwrite = true)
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
        private const val LIBRARY_FILE_NAME = "pd_player_library_v1.json"
        private const val MAX_FOLDER_DEPTH = 64
        private const val MAX_FOLDER_ENTRIES = 20_000
    }
}
