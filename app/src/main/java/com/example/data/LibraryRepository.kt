package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.model.ArchiveConflictStrategy
import com.example.model.ArchiveProgress
import com.example.model.CachedFileHash
import com.example.model.DuplicateScanHistoryEntry
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.ImportIssue
import com.example.model.ImportSummary
import com.example.model.LibraryFolder
import com.example.model.LinkedFolder
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.PersistedLibraryPayload
import com.example.model.PersistedLibraryPayloadV2
import com.example.model.ROOT_FOLDER_ID
import com.example.model.RecycleBinEntry
import com.example.model.SafDocumentNode
import com.example.model.SavedPlaylist
import com.example.model.ScannedFileCandidate
import com.example.model.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.UUID

data class LibraryState(
    val ready: Boolean = false,
    val files: List<FileEntry> = emptyList(),
    val folders: List<LibraryFolder> = listOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library")),
    val playlists: List<SavedPlaylist> = emptyList(),
    val linkedFolders: List<LinkedFolder> = emptyList(),
    val recycleBin: List<RecycleBinEntry> = emptyList(),
    val hashCache: Map<String, CachedFileHash> = emptyMap(),
    val duplicateHistory: List<DuplicateScanHistoryEntry> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.DARK
) {
    val items: List<MediaItem>
        get() = files.mapNotNull { it.toMediaItemOrNull() }

    val totalStorageBytes: Long
        get() = files.filter { !it.isLinkedExternal }.sumOf { it.sizeBytes }

    val totalDisplayBytes: Long
        get() = files.sumOf { it.sizeBytes }

    val recentlyPlayed: List<MediaItem>
        get() = itemsFor(recentOnly = true)

    val recentlyAdded: List<MediaItem>
        get() = items.sortedByDescending { it.addedAt }

    val recentlyOpenedFiles: List<FileEntry>
        get() = files.filter { it.lastOpenedAt != null }
            .sortedByDescending { it.lastOpenedAt ?: 0L }

    val recentlyAddedFiles: List<FileEntry>
        get() = files.sortedByDescending { it.addedAt }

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
    val thumbnailLoader = ThumbnailLoader(context)
    val archiveManager = ArchiveManager(context)
    val storageAnalyzer = StorageAnalyzer(context)
    val duplicateDetector = DuplicateDetector(storage)
    val installedAppsRepo = InstalledAppsRepository(context)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val legacyMetadataFile: File
        get() = File(context.filesDir, LEGACY_LIBRARY_FILE_NAME)
    private val metadataFileV2: File
        get() = File(context.filesDir, LIBRARY_FILE_NAME_V2)

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    fun resolvePlayableUri(item: MediaItem): Uri? = storage.uriForItem(item)

    fun resolveFileUri(entry: FileEntry): Uri? = storage.uriForEntry(entry)

    fun resolveLocalFile(entry: FileEntry): File? {
        if (entry.isLinkedExternal) return null
        val file = storage.fileFor(entry.storedName)
        return if (file.exists() && file.isFile) file else null
    }

    suspend fun initialize() {
        mutex.withLock {
            if (_state.value.ready) return
            val loaded = withContext(Dispatchers.IO) {
                storage.cleanStaleTempFiles()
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

    suspend fun importUris(
        uris: List<Uri>,
        folderId: String = ROOT_FOLDER_ID,
        skipDuplicates: Boolean = true
    ): ImportSummary = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val targetFolderId = if (current.folders.any { it.id == folderId }) folderId else ROOT_FOLDER_ID
            val existingHashes = current.files.mapNotNull { it.contentHash }.toMutableSet()
            val existingNames = current.files.map { it.name.lowercase(Locale.ROOT) to it.sizeBytes }.toMutableSet()
            val newEntries = mutableListOf<FileEntry>()
            val issues = mutableListOf<ImportIssue>()
            var skippedDuplicates = 0

            for (uri in uris) {
                val (name, sizeHint, modifiedHint) = storage.queryDisplayNameSizeAndDates(uri)
                val hintedMime = try {
                    context.contentResolver.getType(uri)
                } catch (_: Exception) {
                    null
                }
                val typeInfo = FileTypeRegistry.classify(name, hintedMime)
                if (skipDuplicates && sizeHint > 0L && (name.lowercase(Locale.ROOT) to sizeHint) in existingNames) {
                    skippedDuplicates++
                    continue
                }
                val ext = typeInfo.extension.ifBlank { "bin" }
                val id = newId("file")
                val storedName = "$id.$ext"
                try {
                    val result = storage.saveFromUri(uri, storedName, typeInfo.category)
                    if (skipDuplicates && result.contentHash in existingHashes) {
                        storage.deleteMediaFile(storedName)
                        skippedDuplicates++
                        continue
                    }
                    existingHashes.add(result.contentHash)
                    existingNames.add(name.lowercase(Locale.ROOT) to result.sizeBytes)
                    val resolvedName = availableFileNameInFolder(
                        name = name,
                        folderId = targetFolderId,
                        excludingId = "",
                        files = current.files + newEntries
                    )
                    val now = System.currentTimeMillis()
                    newEntries.add(
                        FileEntry(
                            id = id,
                            name = resolvedName,
                            storedName = storedName,
                            category = typeInfo.category,
                            mimeType = typeInfo.mimeType,
                            sizeBytes = result.sizeBytes,
                            durationMs = result.durationMs,
                            folderId = targetFolderId,
                            favorite = false,
                            resumeMs = 0L,
                            addedAt = now,
                            createdAt = result.createdAt.takeIf { it > 0L } ?: now,
                            modifiedAt = modifiedHint.takeIf { it > 0L } ?: result.modifiedAt.takeIf { it > 0L } ?: now,
                            contentHash = result.contentHash
                        )
                    )
                } catch (e: Exception) {
                    storage.deleteMediaFile(storedName)
                    issues.add(ImportIssue(name, e.message ?: "Could not import this file."))
                }
            }

            if (newEntries.isNotEmpty()) {
                val updated = current.copy(files = current.files + newEntries)
                savePayload(updated)
                _state.value = updated
            }
            ImportSummary(
                importedCount = newEntries.size,
                skippedDuplicates = skippedDuplicates,
                issues = issues
            )
        }
    }

    suspend fun createTextFile(
        name: String,
        content: String,
        folderId: String = ROOT_FOLDER_ID
    ): FileEntry = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val trimmed = name.trim()
            if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
                throw IllegalArgumentException("Enter a valid file name.")
            }
            val resolvedName = if (trimmed.contains('.')) trimmed else "$trimmed.txt"
            if (current.files.any { it.folderId == folderId && it.name.equals(resolvedName, ignoreCase = true) }) {
                throw IllegalArgumentException("A file with that name already exists in this folder.")
            }
            val typeInfo = FileTypeRegistry.classify(resolvedName)
            val id = newId("doc")
            val storedName = "$id.${typeInfo.extension.ifBlank { "txt" }}"
            val result = storage.writeTextFile(storedName, content)
            val now = System.currentTimeMillis()
            val entry = FileEntry(
                id = id,
                name = resolvedName,
                storedName = storedName,
                category = typeInfo.category,
                mimeType = typeInfo.mimeType,
                sizeBytes = result.sizeBytes,
                folderId = if (current.folders.any { it.id == folderId }) folderId else ROOT_FOLDER_ID,
                addedAt = now,
                createdAt = result.createdAt.takeIf { it > 0L } ?: now,
                modifiedAt = result.modifiedAt.takeIf { it > 0L } ?: now,
                contentHash = result.contentHash
            )
            val updated = current.copy(files = current.files + entry)
            savePayload(updated)
            _state.value = updated
            entry
        }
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
        } catch (e: Exception) {
            issues.add(ImportIssue(rootDoc.name ?: "Folder", e.message ?: "Folder traversal failed."))
        }
        if (collectedUris.isEmpty()) {
            return@withContext ImportSummary(0, 0, issues)
        }
        val summary = importUris(collectedUris, folderId = folderId, skipDuplicates = true)
        summary.copy(issues = issues + summary.issues)
    }

    suspend fun linkExternalFolder(treeUri: Uri): ImportSummary = withContext(Dispatchers.IO) {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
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

        mutex.withLock {
            var current = _state.value
            val existingLinked = current.linkedFolders.find { it.uri == treeUriString }
            val folderId = existingLinked?.folderId ?: run {
                val candidateName = availableFolderName(folderName, ROOT_FOLDER_ID, "", current.folders)
                val newFolder = LibraryFolder(
                    id = newId("folder"),
                    name = candidateName,
                    parentId = ROOT_FOLDER_ID
                )
                current = current.copy(folders = current.folders + newFolder)
                newFolder.id
            }

            val scannedDocs = mutableListOf<DocumentFile>()
            val issues = mutableListOf<ImportIssue>()
            try {
                collectTreeDocs(rootDoc, depth = 0, counter = intArrayOf(0), out = scannedDocs)
            } catch (e: Exception) {
                issues.add(ImportIssue(folderName, e.message ?: "Could not scan folder."))
            }

            val existingUris = current.files.mapNotNull { it.externalUri }.toHashSet()
            val addedEntries = mutableListOf<FileEntry>()
            val now = System.currentTimeMillis()
            for (doc in scannedDocs) {
                val docUriStr = doc.uri.toString()
                if (docUriStr in existingUris) continue
                val docName = doc.name ?: continue
                val typeInfo = FileTypeRegistry.classify(docName, doc.type)
                val duration = if (typeInfo.category == FileCategory.VIDEO || typeInfo.category == FileCategory.AUDIO) {
                    storage.extractDurationMs(doc.uri)
                } else {
                    0L
                }
                val modTime = doc.lastModified().takeIf { it > 0L } ?: now
                addedEntries.add(
                    FileEntry(
                        id = newId("ext"),
                        name = docName,
                        storedName = "",
                        category = typeInfo.category,
                        mimeType = typeInfo.mimeType,
                        sizeBytes = doc.length().coerceAtLeast(0L),
                        durationMs = duration,
                        folderId = folderId,
                        favorite = false,
                        resumeMs = 0L,
                        addedAt = now,
                        createdAt = modTime,
                        modifiedAt = modTime,
                        externalUri = docUriStr,
                        sourceTreeUri = treeUriString
                    )
                )
                existingUris.add(docUriStr)
            }

            val updatedLinked = if (existingLinked != null) {
                current.linkedFolders.map {
                    if (it.uri == treeUriString) it.copy(lastSyncedAt = now, permissionLost = false) else it
                }
            } else {
                current.linkedFolders + LinkedFolder(
                    uri = treeUriString,
                    displayName = folderName,
                    folderId = folderId,
                    addedAt = now,
                    lastSyncedAt = now,
                    permissionLost = false
                )
            }

            val updated = current.copy(
                files = current.files + addedEntries,
                linkedFolders = updatedLinked
            )
            savePayload(updated)
            _state.value = updated
            ImportSummary(
                importedCount = addedEntries.size,
                skippedDuplicates = scannedDocs.size - addedEntries.size,
                issues = issues
            )
        }
    }

    suspend fun syncLinkedFolders() = withContext(Dispatchers.IO) {
        val linkedList = _state.value.linkedFolders
        for (linked in linkedList) {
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
            val updatedPlaylists = current.playlists.map { pl ->
                pl.copy(itemIds = pl.itemIds.filterNot { it in removedIds })
            }
            val updated = current.copy(
                files = current.files.filterNot { it.sourceTreeUri == uriString },
                linkedFolders = current.linkedFolders.filterNot { it.uri == uriString },
                playlists = updatedPlaylists
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun listSafDirectory(treeUri: Uri, currentDirUri: Uri? = null): List<SafDocumentNode> =
        withContext(Dispatchers.IO) {
            val targetDoc = if (currentDirUri == null || currentDirUri == treeUri) {
                DocumentFile.fromTreeUri(context, treeUri)
            } else {
                DocumentFile.fromTreeUri(context, currentDirUri)
                    ?: DocumentFile.fromSingleUri(context, currentDirUri)
            }
            if (targetDoc == null || !targetDoc.exists() || !targetDoc.canRead()) {
                throw SecurityException("Access to this folder is unavailable or was revoked.")
            }
            val treeStr = treeUri.toString()
            targetDoc.listFiles().mapNotNull { doc ->
                val name = doc.name ?: return@mapNotNull null
                val isDir = doc.isDirectory
                val typeInfo = if (isDir) null else FileTypeRegistry.classify(name, doc.type)
                SafDocumentNode(
                    uriString = doc.uri.toString(),
                    treeUriString = treeStr,
                    name = name,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else doc.length().coerceAtLeast(0L),
                    modifiedAt = doc.lastModified().coerceAtLeast(0L),
                    mimeType = doc.type,
                    category = typeInfo?.category ?: FileCategory.OTHER,
                    canWrite = doc.canWrite(),
                    canDelete = doc.canWrite()
                )
            }.sortedWith(compareBy<SafDocumentNode> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
        }

    suspend fun createSafSubfolder(parentUri: Uri, treeUri: Uri, name: String): SafDocumentNode =
        withContext(Dispatchers.IO) {
            val trimmed = name.trim()
            if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
                throw IllegalArgumentException("Enter a valid folder name.")
            }
            val parent = DocumentFile.fromTreeUri(context, parentUri)
                ?: throw IllegalStateException("Cannot access destination folder.")
            if (!parent.canWrite()) {
                throw SecurityException("This storage provider granted read-only access.")
            }
            if (parent.findFile(trimmed) != null) {
                throw IllegalArgumentException("A folder with that name already exists.")
            }
            val created = parent.createDirectory(trimmed)
                ?: throw IllegalStateException("Could not create folder in external storage.")
            SafDocumentNode(
                uriString = created.uri.toString(),
                treeUriString = treeUri.toString(),
                name = created.name ?: trimmed,
                isDirectory = true,
                sizeBytes = 0L,
                modifiedAt = created.lastModified().coerceAtLeast(0L),
                mimeType = null,
                category = FileCategory.OTHER,
                canWrite = created.canWrite(),
                canDelete = created.canWrite()
            )
        }

    suspend fun renameSafDocument(docUri: Uri, newName: String) = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid name.")
        }
        val doc = DocumentFile.fromSingleUri(context, docUri)
            ?: throw IllegalStateException("Cannot access document.")
        if (!doc.canWrite()) {
            throw SecurityException("This document is read-only.")
        }
        if (!doc.renameTo(trimmed)) {
            throw IllegalStateException("Rename failed on this storage provider.")
        }
        mutex.withLock {
            val current = _state.value
            val uriStr = docUri.toString()
            if (current.files.any { it.externalUri == uriStr }) {
                val updated = current.copy(
                    files = current.files.map {
                        if (it.externalUri == uriStr) {
                            val typeInfo = FileTypeRegistry.classify(trimmed, it.mimeType)
                            it.copy(
                                name = trimmed,
                                category = typeInfo.category,
                                mimeType = typeInfo.mimeType
                            )
                        } else it
                    }
                )
                savePayload(updated)
                _state.value = updated
            }
        }
    }

    suspend fun deleteSafDocument(docUri: Uri) = withContext(Dispatchers.IO) {
        val doc = DocumentFile.fromSingleUri(context, docUri)
            ?: throw IllegalStateException("Cannot access document.")
        if (!doc.canWrite()) {
            throw SecurityException("This document is read-only.")
        }
        if (!doc.delete()) {
            throw IllegalStateException("Could not delete this external file.")
        }
        mutex.withLock {
            val current = _state.value
            val uriStr = docUri.toString()
            val removedIds = current.files.filter { it.externalUri == uriStr }.map { it.id }.toSet()
            if (removedIds.isNotEmpty()) {
                val updated = current.copy(
                    files = current.files.filterNot { it.id in removedIds },
                    playlists = current.playlists.map { pl ->
                        pl.copy(itemIds = pl.itemIds.filterNot { it in removedIds })
                    }
                )
                savePayload(updated)
                _state.value = updated
            }
        }
    }

    suspend fun exportEntriesToSafDirectory(entryIds: Set<String>, targetDirUri: Uri): Int =
        withContext(Dispatchers.IO) {
            val targetDir = DocumentFile.fromTreeUri(context, targetDirUri)
                ?: throw IllegalStateException("Cannot open selected destination folder.")
            if (!targetDir.canWrite()) {
                throw SecurityException("The selected destination folder is read-only.")
            }
            val entries = _state.value.files.filter { it.id in entryIds }
            var exported = 0
            for (entry in entries) {
                val sourceUri = resolveFileUri(entry) ?: continue
                var destName = entry.name
                var suffix = 2
                while (targetDir.findFile(destName) != null) {
                    val dot = entry.name.lastIndexOf('.')
                    destName = if (dot > 0) {
                        "${entry.name.substring(0, dot)} ($suffix)${entry.name.substring(dot)}"
                    } else {
                        "${entry.name} ($suffix)"
                    }
                    suffix++
                }
                val created = targetDir.createFile(entry.mimeType, destName)
                    ?: throw IllegalStateException("Could not create ${entry.name} in destination.")
                try {
                    val input = context.contentResolver.openInputStream(sourceUri)
                        ?: throw IllegalStateException("Cannot read ${entry.name}")
                    val output = context.contentResolver.openOutputStream(created.uri)
                        ?: throw IllegalStateException("Cannot write ${entry.name}")
                    input.use { ins ->
                        output.use { outs ->
                            ins.copyTo(outs, bufferSize = 64 * 1024)
                        }
                    }
                    exported++
                } catch (e: Exception) {
                    created.delete()
                    throw e
                }
            }
            exported
        }

    suspend fun toggleFavorite(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val updated = current.copy(
                files = current.files.map { if (it.id == id) it.copy(favorite = !it.favorite) else it }
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun recordOpened(id: String, durationMs: Long = 0L) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val now = System.currentTimeMillis()
            val updated = current.copy(
                files = current.files.map {
                    if (it.id == id) {
                        it.copy(
                            lastOpenedAt = now,
                            durationMs = if (durationMs > 0L) durationMs else it.durationMs
                        )
                    } else it
                }
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun saveResumePosition(id: String, positionMs: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val clamped = positionMs.coerceAtLeast(0L)
            val existing = current.files.find { it.id == id } ?: return@withContext
            if (existing.resumeMs == clamped) return@withContext
            val updated = current.copy(
                files = current.files.map { if (it.id == id) it.copy(resumeMs = clamped) else it }
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun updatePdfReadingState(id: String, lastPage: Int, bookmarks: List<Int>) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val current = _state.value
                val updated = current.copy(
                    files = current.files.map {
                        if (it.id == id) {
                            it.copy(
                                lastPdfPage = lastPage.coerceAtLeast(0),
                                pdfBookmarks = bookmarks.distinct().sorted(),
                                lastOpenedAt = System.currentTimeMillis()
                            )
                        } else it
                    }
                )
                savePayload(updated)
                _state.value = updated
            }
        }

    suspend fun computeSha256ForEntry(id: String): String? = withContext(Dispatchers.IO) {
        val entry = _state.value.files.find { it.id == id } ?: return@withContext null
        if (!entry.contentHash.isNullOrBlank()) return@withContext entry.contentHash
        val computed = if (entry.isLinkedExternal) {
            storage.computeSha256ForUri(Uri.parse(entry.externalUri))
        } else {
            storage.computeSha256ForFile(storage.fileFor(entry.storedName))
        }
        if (!computed.isNullOrBlank()) {
            mutex.withLock {
                val current = _state.value
                val updated = current.copy(
                    files = current.files.map { if (it.id == id) it.copy(contentHash = computed) else it }
                )
                savePayload(updated)
                _state.value = updated
            }
        }
        computed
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
            val resolvedName = if (ext.isNotEmpty() && !trimmed.contains('.')) {
                "$trimmed.$ext"
            } else {
                trimmed
            }
            if (current.files.any {
                    it.id != id && it.folderId == target.folderId && it.name.equals(resolvedName, ignoreCase = true)
                }
            ) {
                throw IllegalArgumentException("A file with that name already exists in this folder.")
            }
            val typeInfo = FileTypeRegistry.classify(resolvedName, target.mimeType)
            val updated = current.copy(
                files = current.files.map {
                    if (it.id == id) {
                        it.copy(
                            name = resolvedName,
                            category = typeInfo.category,
                            mimeType = typeInfo.mimeType,
                            modifiedAt = System.currentTimeMillis()
                        )
                    } else it
                }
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
            val updatedFiles = current.files.map {
                if (it.folderId == id) it.copy(folderId = parentId) else it
            }
            val updated = current.copy(folders = remaining, files = updatedFiles)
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
            val working = current.files.toMutableList()
            for (i in working.indices) {
                val f = working[i]
                if (f.id in ids && f.folderId != folderId) {
                    val safeName = availableFileNameInFolder(f.name, folderId, f.id, working)
                    working[i] = f.copy(folderId = folderId, name = safeName)
                }
            }
            val updated = current.copy(files = working)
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
            val added = mutableListOf<FileEntry>()
            val now = System.currentTimeMillis()
            for (source in current.files.filter { it.id in ids }) {
                val newItemId = newId("copy")
                val ext = FileTypeRegistry.extensionOf(source.name).ifBlank { "bin" }
                val storedName = "$newItemId.$ext"
                val sizeBytes = if (source.isLinkedExternal) {
                    val uri = Uri.parse(source.externalUri)
                    val res = storage.saveFromUri(uri, storedName, source.category)
                    res.sizeBytes
                } else {
                    storage.copyMediaFile(source.storedName, storedName)
                }
                val safeName = availableFileNameInFolder(
                    name = source.name,
                    folderId = targetFolderId,
                    excludingId = "",
                    files = current.files + added
                )
                added.add(
                    source.copy(
                        id = newItemId,
                        name = safeName,
                        storedName = storedName,
                        sizeBytes = sizeBytes,
                        folderId = targetFolderId,
                        favorite = false,
                        resumeMs = 0L,
                        lastOpenedAt = null,
                        addedAt = now,
                        createdAt = now,
                        modifiedAt = now,
                        externalUri = null,
                        sourceTreeUri = null
                    )
                )
            }
            if (added.isNotEmpty()) {
                val updated = current.copy(files = current.files + added)
                savePayload(updated)
                _state.value = updated
            }
            added.size
        }
    }

    suspend fun duplicateItem(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val source = current.files.find { it.id == id } ?: return@withContext
            if (source.isLinkedExternal) {
                throw IllegalStateException("External folder links cannot be duplicated in-place. Use Copy to folder instead.")
            }
            val newItemId = newId("copy")
            val ext = source.storedName.substringAfterLast('.', "bin")
            val storedName = "$newItemId.$ext"
            val sizeBytes = storage.copyMediaFile(source.storedName, storedName)
            val candidateName = availableFileNameInFolder(
                name = copyName(source.name),
                folderId = source.folderId,
                excludingId = "",
                files = current.files
            )
            val now = System.currentTimeMillis()
            val copyEntry = source.copy(
                id = newItemId,
                name = candidateName,
                storedName = storedName,
                sizeBytes = sizeBytes,
                favorite = false,
                resumeMs = 0L,
                lastOpenedAt = null,
                addedAt = now,
                createdAt = now,
                modifiedAt = now
            )
            val updated = current.copy(files = current.files + copyEntry)
            savePayload(updated)
            _state.value = updated
        }
    }

    /**
     * Soft-deletes app-owned files to the Recycle Bin; unlinks external SAF references cleanly.
     */
    suspend fun deleteItems(ids: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val toRemove = current.files.filter { it.id in ids }
            val newRecycled = mutableListOf<RecycleBinEntry>()
            val now = System.currentTimeMillis()

            for (entry in toRemove) {
                if (!entry.isLinkedExternal && entry.storedName.isNotBlank()) {
                    val recName = "rec_${entry.id}_${storage.sanitizeStoredName(entry.storedName)}"
                    val moved = storage.moveToRecycleBin(entry.storedName, recName)
                    if (moved) {
                        val path = current.folderPath(entry.folderId).joinToString(" / ") { it.name }
                            .ifBlank { "Library" }
                        newRecycled.add(
                            RecycleBinEntry(
                                id = newId("rec"),
                                entry = entry,
                                recycledFileName = recName,
                                deletedAt = now,
                                originalFolderId = entry.folderId,
                                originalFolderPath = path
                            )
                        )
                    } else {
                        storage.deleteMediaFile(entry.storedName)
                    }
                }
            }

            val updatedPlaylists = current.playlists.map { pl ->
                pl.copy(itemIds = pl.itemIds.filterNot { it in ids })
            }
            val updated = current.copy(
                files = current.files.filterNot { it.id in ids },
                playlists = updatedPlaylists,
                recycleBin = newRecycled + current.recycleBin
            )
            savePayload(updated)
            _state.value = updated
        }
    }

    suspend fun restoreFromRecycleBin(recycleIds: Set<String>): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val validFolders = current.folders.map { it.id }.toSet()
            val toRestore = current.recycleBin.filter { it.id in recycleIds }
            val restoredEntries = mutableListOf<FileEntry>()
            val restoredIds = mutableSetOf<String>()

            for (rec in toRestore) {
                val targetFolder = if (rec.originalFolderId in validFolders) rec.originalFolderId else ROOT_FOLDER_ID
                val safeStored = rec.entry.storedName.ifBlank { "${rec.entry.id}.bin" }
                if (storage.restoreFromRecycleBin(rec.recycledFileName, safeStored)) {
                    val resolvedName = availableFileNameInFolder(
                        name = rec.entry.name,
                        folderId = targetFolder,
                        excludingId = "",
                        files = current.files + restoredEntries
                    )
                    restoredEntries.add(
                        rec.entry.copy(
                            name = resolvedName,
                            storedName = safeStored,
                            folderId = targetFolder
                        )
                    )
                    restoredIds.add(rec.id)
                }
            }

            val updated = current.copy(
                files = current.files + restoredEntries,
                recycleBin = current.recycleBin.filterNot { it.id in restoredIds }
            )
            savePayload(updated)
            _state.value = updated
            restoredEntries.size
        }
    }

    suspend fun permanentlyDeleteFromRecycleBin(recycleIds: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val targets = current.recycleBin.filter { it.id in recycleIds }
            for (rec in targets) {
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

    suspend fun extractArchiveIntoLibrary(
        archiveUri: Uri,
        targetFolderId: String,
        conflictStrategy: ArchiveConflictStrategy,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): ImportSummary = withContext(Dispatchers.IO) {
        val tempExtractDir = File(context.cacheDir, "extract_${UUID.randomUUID().toString().take(8)}")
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
            val uris = result.extractedFiles.map { Uri.fromFile(it) }
            val summary = importUris(
                uris = uris,
                folderId = targetFolderId,
                skipDuplicates = false
            )
            summary.copy(skippedDuplicates = result.skippedCount)
        } finally {
            tempExtractDir.deleteRecursively()
        }
    }

    suspend fun createZipFromEntries(
        entryIds: Set<String>,
        archiveName: String,
        targetFolderId: String,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): FileEntry = withContext(Dispatchers.IO) {
        val current = _state.value
        val selectedEntries = current.files.filter { it.id in entryIds }
        val sources = selectedEntries.mapNotNull { entry ->
            resolveFileUri(entry)?.let { entry.name to it }
        }
        if (sources.isEmpty()) {
            throw IllegalStateException("No readable files selected for compression.")
        }
        val cleanZipName = archiveName.trim().let { raw ->
            if (raw.isEmpty() || raw.contains('/') || raw.contains('\\')) {
                throw IllegalArgumentException("Enter a valid archive name.")
            }
            if (raw.lowercase(Locale.ROOT).endsWith(".zip")) raw else "$raw.zip"
        }

        val id = newId("zip")
        val storedName = "$id.zip"
        val outFile = storage.targetFileForNew(storedName)
        val sizeBytes = archiveManager.createZipFromSources(sources, outFile, onProgress)
        val hash = storage.computeSha256ForFile(outFile)
        val (created, modified) = storage.extractTimestamps(outFile)
        val now = System.currentTimeMillis()

        mutex.withLock {
            val latest = _state.value
            val resolvedFolder = if (latest.folders.any { it.id == targetFolderId }) targetFolderId else ROOT_FOLDER_ID
            val safeName = availableFileNameInFolder(cleanZipName, resolvedFolder, "", latest.files)
            val zipEntry = FileEntry(
                id = id,
                name = safeName,
                storedName = storedName,
                category = FileCategory.ARCHIVE,
                mimeType = "application/zip",
                sizeBytes = sizeBytes,
                folderId = resolvedFolder,
                addedAt = now,
                createdAt = created.takeIf { it > 0L } ?: now,
                modifiedAt = modified.takeIf { it > 0L } ?: now,
                contentHash = hash
            )
            val updated = latest.copy(files = latest.files + zipEntry)
            savePayload(updated)
            _state.value = updated
            zipEntry
        }
    }

    fun collectScanCandidates(): List<ScannedFileCandidate> {
        val current = _state.value
        val byFolderPath = current.folders.associate { f ->
            f.id to current.folderPath(f.id).joinToString(" / ") { it.name }.ifBlank { "Library" }
        }
        return current.files.map { entry ->
            val localPath = if (!entry.isLinkedExternal && entry.storedName.isNotBlank()) {
                val f = storage.fileFor(entry.storedName)
                if (f.exists() && f.isFile) f.absolutePath else null
            } else {
                null
            }
            ScannedFileCandidate(
                id = entry.id,
                name = entry.name,
                category = entry.category,
                mimeType = entry.mimeType,
                sizeBytes = entry.sizeBytes,
                modifiedAt = entry.modifiedAt.takeIf { it > 0L } ?: entry.addedAt,
                locationLabel = byFolderPath[entry.folderId] ?: "Library",
                libraryFileId = entry.id,
                localFilePath = localPath,
                externalUriString = entry.externalUri,
                isReadOnlyExternal = entry.isLinkedExternal
            )
        }
    }

    suspend fun saveDuplicateScanOutput(output: DuplicateScanOutput) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _state.value
            val newHistory = (listOf(output.historyEntry) + current.duplicateHistory).take(20)
            val updated = current.copy(
                hashCache = output.updatedHashCache,
                duplicateHistory = newHistory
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
                    } else pl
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

    private fun collectTreeUris(
        dir: DocumentFile,
        depth: Int,
        counter: IntArray,
        out: MutableList<Uri>
    ) {
        if (depth > MAX_FOLDER_DEPTH) {
            throw IllegalStateException("The selected folder tree is too deep.")
        }
        for (entry in dir.listFiles()) {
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

    private fun collectTreeDocs(
        dir: DocumentFile,
        depth: Int,
        counter: IntArray,
        out: MutableList<DocumentFile>
    ) {
        if (depth > MAX_FOLDER_DEPTH) {
            throw IllegalStateException("The selected folder tree is too deep.")
        }
        for (entry in dir.listFiles()) {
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
        val savedTheme = try {
            ThemeMode.valueOf(prefs.getString(THEME_KEY, ThemeMode.DARK.name) ?: ThemeMode.DARK.name)
        } catch (_: Exception) {
            ThemeMode.DARK
        }

        val payloadV2: PersistedLibraryPayloadV2 = when {
            metadataFileV2.exists() -> {
                try {
                    json.decodeFromString<PersistedLibraryPayloadV2>(metadataFileV2.readText())
                } catch (_: Exception) {
                    PersistedLibraryPayloadV2()
                }
            }
            legacyMetadataFile.exists() -> {
                try {
                    val v1 = json.decodeFromString<PersistedLibraryPayload>(legacyMetadataFile.readText())
                    PersistedLibraryPayloadV2(
                        files = v1.items.map { FileEntry.fromMediaItem(it) },
                        folders = v1.folders,
                        playlists = v1.playlists,
                        linkedFolders = v1.linkedFolders
                    )
                } catch (_: Exception) {
                    PersistedLibraryPayloadV2()
                }
            }
            else -> PersistedLibraryPayloadV2()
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
            } else if (storage.hasMediaFile(entry.storedName)) {
                entry.copy(folderId = resolvedFolderId)
            } else {
                null
            }
        }

        val verifiedRecycle = payloadV2.recycleBin.filter { rec ->
            storage.recycleFileFor(rec.recycledFileName).exists()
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

        val state = LibraryState(
            ready = true,
            files = verifiedFiles,
            folders = normalizedFolders,
            playlists = verifiedPlaylists,
            linkedFolders = verifiedLinked,
            recycleBin = verifiedRecycle,
            hashCache = payloadV2.hashCache,
            duplicateHistory = payloadV2.duplicateHistory,
            themeMode = savedTheme
        )
        if (!metadataFileV2.exists() || verifiedFiles.size != payloadV2.files.size || verifiedRecycle.size != payloadV2.recycleBin.size) {
            savePayload(state)
        }
        return state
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

    private fun availableFileNameInFolder(
        name: String,
        folderId: String,
        excludingId: String,
        files: List<FileEntry>
    ): String {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var candidate = name
        var suffix = 2
        while (files.any {
                it.id != excludingId &&
                    it.folderId == folderId &&
                    it.name.equals(candidate, ignoreCase = true)
            }
        ) {
            candidate = "$base ($suffix)$ext"
            suffix++
        }
        return candidate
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
        }
    }

    private fun newId(prefix: String): String =
        "${prefix}_${System.currentTimeMillis().toString(36)}_${UUID.randomUUID().toString().take(6)}"

    companion object {
        private const val PREFS_NAME = "pd_player_prefs"
        private const val THEME_KEY = "pd_player_theme_mode"
        private const val LEGACY_LIBRARY_FILE_NAME = "pd_player_library_v1.json"
        private const val LIBRARY_FILE_NAME_V2 = "pd_player_library_v2.json"
        private const val MAX_FOLDER_DEPTH = 64
        private const val MAX_FOLDER_ENTRIES = 20_000
    }
}
