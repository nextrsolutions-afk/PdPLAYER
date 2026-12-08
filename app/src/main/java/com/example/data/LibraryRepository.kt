package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.data.db.FileEntity
import com.example.data.db.FileMetadataEntity
import com.example.data.db.FilePermissionEntity
import com.example.data.db.FolderEntity
import com.example.data.db.JsonToRoomMigrator
import com.example.data.db.PdPlayerDatabase
import com.example.data.db.PlaylistEntity
import com.example.data.db.PlaylistItemEntity
import com.example.data.db.StorageScanHistoryEntity
import com.example.data.db.UserPreferenceEntity
import com.example.data.storage.DeviceStorageAnalyzer
import com.example.data.storage.LocalLibraryStorageProvider
import com.example.data.storage.SafExternalStorageProvider
import com.example.data.storage.StorageProviderDescriptor
import com.example.model.DeviceStorageInfo
import com.example.model.FileCategory
import com.example.model.ImportIssue
import com.example.model.ImportSummary
import com.example.model.LibraryFolder
import com.example.model.LinkedFolder
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SavedPlaylist
import com.example.model.StorageScanRecord
import com.example.model.ThemeMode
import com.example.model.fileCategoryForName
import com.example.model.mediaKindForName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

data class LibraryState(
    val ready: Boolean = false,
    val items: List<MediaItem> = emptyList(),
    val trashedItems: List<MediaItem> = emptyList(),
    val folders: List<LibraryFolder> = listOf(LibraryFolder(id = ROOT_FOLDER_ID, name = "Library")),
    val playlists: List<SavedPlaylist> = emptyList(),
    val linkedFolders: List<LinkedFolder> = emptyList(),
    val scanHistory: List<StorageScanRecord> = emptyList(),
    val storageInfo: DeviceStorageInfo = DeviceStorageInfo(),
    val storageProviders: List<StorageProviderDescriptor> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.DARK
) {
    val totalStorageBytes: Long
        get() = items.filter { !it.isLinkedExternal }.sumOf { it.sizeBytes }

    val recentlyPlayed: List<MediaItem>
        get() = itemsFor(recentOnly = true)

    val recentlyAdded: List<MediaItem>
        get() = items.sortedByDescending { it.addedAt }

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
        category: FileCategory? = null,
        folderId: String? = null,
        favoritesOnly: Boolean = false,
        recentOnly: Boolean = false
    ): List<MediaItem> {
        val filtered = items.filter { item ->
            if (kind != null && item.kind != kind) return@filter false
            if (category != null && item.category != category) return@filter false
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
    private val db: PdPlayerDatabase = PdPlayerDatabase.getInstance(context)
) {

    private val storage = MediaStorage(context)
    private val storageAnalyzer = DeviceStorageAnalyzer(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    private var initialized = false

    fun resolvePlayableUri(item: MediaItem): Uri? = storage.uriForItem(item)

    suspend fun initialize() {
        mutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                JsonToRoomMigrator.migrateIfNeeded(context, db)
                verifyPrivateFilesAndPermissions()
            }
            initialized = true
        }
        observeDatabase()
    }

    private fun observeDatabase() {
        scope.launch {
            val baseFlow = combine(
                db.fileDao().observeActiveFiles(),
                db.fileDao().observeTrashedFiles(),
                db.folderDao().observeFolders(),
                db.playlistDao().observePlaylists(),
                db.playlistDao().observePlaylistItems()
            ) { activeFiles, trashedFiles, folders, playlists, playlistItems ->
                Tuple5(activeFiles, trashedFiles, folders, playlists, playlistItems)
            }

            combine(
                baseFlow,
                db.permissionDao().observePermissions(),
                db.scanHistoryDao().observeRecentScans(),
                db.preferenceDao().observeValue(PREF_THEME_KEY)
            ) { base, permissions, scans, themeStr ->
                val activeDomain = base.first.map { it.toDomain() }
                val trashedDomain = base.second.map { it.toDomain() }
                val folderDomain = normalizeFolderParents(
                    base.third.map { LibraryFolder(it.id, it.name, it.parentId, it.createdAt) }
                )
                val itemsByPlaylist = base.fifth.groupBy { it.playlistId }
                val playlistDomain = base.fourth.map { pl ->
                    SavedPlaylist(
                        id = pl.id,
                        name = pl.name,
                        itemIds = itemsByPlaylist[pl.id].orEmpty().sortedBy { it.sortOrder }.map { it.fileId },
                        createdAt = pl.createdAt
                    )
                }
                val linkedDomain = permissions.map {
                    LinkedFolder(it.treeUri, it.displayName, it.folderId, it.addedAt, it.lastSyncedAt, it.permissionLost)
                }
                val scanDomain = scans.map {
                    StorageScanRecord(it.id, it.scannedAt, it.sourceLabel, it.filesFound, it.totalBytes, it.status)
                }
                val themeMode = try {
                    ThemeMode.valueOf(themeStr ?: ThemeMode.DARK.name)
                } catch (_: Exception) {
                    ThemeMode.DARK
                }

                val privateBytes = storage.totalPrivateBytes()
                val storageInfo = storageAnalyzer.inspect(activeDomain, trashedDomain, privateBytes)

                val localProvider = LocalLibraryStorageProvider(
                    itemCountProvider = { activeDomain.count { !it.isLinkedExternal } },
                    privateBytesProvider = { privateBytes }
                ).inspectStatus()
                val safProvider = SafExternalStorageProvider(
                    linkedCountProvider = { linkedDomain.size },
                    externalItemCountProvider = { activeDomain.count { it.isLinkedExternal } }
                ).inspectStatus()

                LibraryState(
                    ready = true,
                    items = activeDomain,
                    trashedItems = trashedDomain,
                    folders = folderDomain,
                    playlists = playlistDomain,
                    linkedFolders = linkedDomain,
                    scanHistory = scanDomain,
                    storageInfo = storageInfo,
                    storageProviders = listOf(localProvider, safProvider),
                    themeMode = themeMode
                )
            }.collect { next ->
                _state.value = next
            }
        }
    }

    private suspend fun verifyPrivateFilesAndPermissions() {
        val active = db.fileDao().getAllActiveOnce() + db.fileDao().getAllTrashedOnce()
        val missingIds = active.filter { it.externalUri.isNullOrBlank() && !storage.hasMediaFile(it.storedName) }.map { it.id }
        if (missingIds.isNotEmpty()) {
            db.fileDao().deleteByIds(missingIds)
        }
        val persistedUris = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toHashSet()
        for (perm in db.permissionDao().getAllOnce()) {
            val lost = perm.treeUri !in persistedUris
            if (perm.permissionLost != lost) {
                db.permissionDao().setPermissionLost(perm.treeUri, lost)
            }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) = withContext(Dispatchers.IO) {
        db.preferenceDao().put(
            UserPreferenceEntity(PREF_THEME_KEY, mode.name, System.currentTimeMillis())
        )
    }

    suspend fun importUris(
        uris: List<Uri>,
        folderId: String = ROOT_FOLDER_ID,
        skipDuplicates: Boolean = true,
        sourceLabel: String = "Manual import"
    ): ImportSummary = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existingFolders = db.folderDao().getAllOnce()
            val targetFolderId = if (existingFolders.any { it.id == folderId }) folderId else ROOT_FOLDER_ID
            val existing = db.fileDao().getAllActiveOnce()
            val existingHashes = existing.mapNotNull { it.contentHash }.toMutableSet()
            val existingNames = existing.map { it.name.lowercase(Locale.ROOT) to it.sizeBytes }.toMutableSet()

            val insertedEntities = mutableListOf<FileEntity>()
            val issues = mutableListOf<ImportIssue>()
            var skippedDuplicates = 0
            var totalBytesImported = 0L

            for (uri in uris) {
                val (name, sizeHint, mimeHint) = storage.queryDisplayNameSizeMime(uri)
                val kind = mediaKindForName(name)
                val category = fileCategoryForName(name)

                if (skipDuplicates && sizeHint > 0L && (name.lowercase(Locale.ROOT) to sizeHint) in existingNames) {
                    skippedDuplicates++
                    continue
                }
                val ext = name.substringAfterLast('.', "bin").lowercase(Locale.ROOT)
                val id = newId("file")
                val storedName = "$id.$ext"
                try {
                    val result = storage.saveFromUri(uri, storedName, id, name)
                    if (skipDuplicates && result.contentHash in existingHashes) {
                        storage.deleteMediaFile(storedName, result.metadata.thumbnailPath)
                        skippedDuplicates++
                        continue
                    }
                    existingHashes.add(result.contentHash)
                    existingNames.add(name.lowercase(Locale.ROOT) to result.sizeBytes)
                    totalBytesImported += result.sizeBytes

                    insertedEntities.add(
                        FileEntity(
                            id = id,
                            name = name,
                            storedName = storedName,
                            kind = kind?.name,
                            category = category.name,
                            mimeType = result.mimeType ?: mimeHint,
                            sizeBytes = result.sizeBytes,
                            durationMs = result.metadata.durationMs,
                            folderId = targetFolderId,
                            favorite = false,
                            lastPlayedAt = null,
                            resumeMs = 0L,
                            addedAt = System.currentTimeMillis(),
                            externalUri = null,
                            sourceTreeUri = null,
                            contentHash = result.contentHash,
                            thumbnailPath = result.metadata.thumbnailPath
                        )
                    )
                    if (result.metadata.width > 0 || result.metadata.bitrate > 0) {
                        db.fileMetadataDao().upsert(
                            FileMetadataEntity(
                                fileId = id,
                                width = result.metadata.width,
                                height = result.metadata.height,
                                bitrate = result.metadata.bitrate,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                } catch (e: Exception) {
                    storage.deleteMediaFile(storedName)
                    issues.add(ImportIssue(name, e.message ?: "Could not import this file."))
                }
            }

            if (insertedEntities.isNotEmpty()) {
                db.fileDao().upsertAll(insertedEntities)
            }
            db.scanHistoryDao().insert(
                StorageScanHistoryEntity(
                    scannedAt = System.currentTimeMillis(),
                    sourceLabel = sourceLabel,
                    filesFound = insertedEntities.size,
                    totalBytes = totalBytesImported,
                    status = if (issues.isEmpty()) "Completed" else "Completed with ${issues.size} issues"
                )
            )
            ImportSummary(
                importedCount = insertedEntities.size,
                skippedDuplicates = skippedDuplicates,
                issues = issues
            )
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
            collectTreeMediaUris(rootDoc, depth = 0, counter = intArrayOf(0), out = collectedUris)
        } catch (e: Exception) {
            issues.add(ImportIssue(rootDoc.name ?: "Folder", e.message ?: "Folder traversal failed."))
        }
        if (collectedUris.isEmpty()) {
            return@withContext ImportSummary(0, 0, issues)
        }
        val summary = importUris(
            uris = collectedUris,
            folderId = folderId,
            skipDuplicates = true,
            sourceLabel = "Folder copy: ${rootDoc.name ?: "Folder"}"
        )
        summary.copy(issues = issues + summary.issues)
    }

    suspend fun linkExternalFolder(treeUri: Uri): ImportSummary = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        }

        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext ImportSummary(0, 0, listOf(ImportIssue("Folder", "Could not access selected folder.")))
        val folderName = rootDoc.name?.takeIf { it.isNotBlank() } ?: "External folder"
        val treeUriString = treeUri.toString()

        mutex.withLock {
            val allFolders = db.folderDao().getAllOnce().map { LibraryFolder(it.id, it.name, it.parentId, it.createdAt) }
            val existingPerm = db.permissionDao().getAllOnce().find { it.treeUri == treeUriString }
            val folderId = existingPerm?.folderId ?: run {
                val candidate = availableFolderName(folderName, ROOT_FOLDER_ID, "", allFolders)
                val newFid = newId("folder")
                db.folderDao().upsert(
                    FolderEntity(id = newFid, name = candidate, parentId = ROOT_FOLDER_ID, createdAt = System.currentTimeMillis())
                )
                newFid
            }

            val scannedDocs = mutableListOf<DocumentFile>()
            val issues = mutableListOf<ImportIssue>()
            try {
                collectTreeMediaDocs(rootDoc, depth = 0, counter = intArrayOf(0), out = scannedDocs)
            } catch (e: Exception) {
                issues.add(ImportIssue(folderName, e.message ?: "Could not scan folder."))
            }

            val existingUris = db.fileDao().getAllActiveOnce().mapNotNull { it.externalUri }.toHashSet()
            val addedEntities = mutableListOf<FileEntity>()
            var totalBytes = 0L

            for (doc in scannedDocs) {
                val docUriStr = doc.uri.toString()
                if (docUriStr in existingUris) continue
                val docName = doc.name ?: continue
                val kind = mediaKindForName(docName) ?: continue
                val id = newId("ext")
                val meta = storage.extractMetadataAndThumbnail(doc.uri, id, FileCategory.VIDEOS.takeIf { kind == MediaKind.VIDEO } ?: FileCategory.AUDIO)
                val length = doc.length().coerceAtLeast(0L)
                totalBytes += length
                addedEntities.add(
                    FileEntity(
                        id = id,
                        name = docName,
                        storedName = "",
                        kind = kind.name,
                        category = fileCategoryForName(docName).name,
                        mimeType = doc.type,
                        sizeBytes = length,
                        durationMs = meta.durationMs,
                        folderId = folderId,
                        favorite = false,
                        lastPlayedAt = null,
                        resumeMs = 0L,
                        addedAt = System.currentTimeMillis(),
                        externalUri = docUriStr,
                        sourceTreeUri = treeUriString,
                        contentHash = null,
                        thumbnailPath = meta.thumbnailPath
                    )
                )
                existingUris.add(docUriStr)
            }

            if (addedEntities.isNotEmpty()) {
                db.fileDao().upsertAll(addedEntities)
            }
            val now = System.currentTimeMillis()
            db.permissionDao().upsert(
                FilePermissionEntity(
                    treeUri = treeUriString,
                    displayName = folderName,
                    folderId = folderId,
                    addedAt = existingPerm?.addedAt ?: now,
                    lastSyncedAt = now,
                    permissionLost = false
                )
            )
            db.scanHistoryDao().insert(
                StorageScanHistoryEntity(
                    scannedAt = now,
                    sourceLabel = "SAF Folder: $folderName",
                    filesFound = addedEntities.size,
                    totalBytes = totalBytes,
                    status = "Synced"
                )
            )
            ImportSummary(
                importedCount = addedEntities.size,
                skippedDuplicates = scannedDocs.size - addedEntities.size,
                issues = issues
            )
        }
    }

    suspend fun syncLinkedFolders() = withContext(Dispatchers.IO) {
        for (perm in db.permissionDao().getAllOnce()) {
            val treeUri = Uri.parse(perm.treeUri)
            val doc = DocumentFile.fromTreeUri(context, treeUri)
            val canRead = doc != null && doc.exists() && doc.canRead()
            if (!canRead) {
                db.permissionDao().setPermissionLost(perm.treeUri, true)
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
        db.fileDao().deleteBySourceTree(uriString)
        db.permissionDao().delete(uriString)
    }

    suspend fun runStorageIntegrityScan(): StorageScanRecord = withContext(Dispatchers.IO) {
        verifyPrivateFilesAndPermissions()
        val active = db.fileDao().getAllActiveOnce()
        val total = active.sumOf { it.sizeBytes }
        val record = StorageScanHistoryEntity(
            scannedAt = System.currentTimeMillis(),
            sourceLabel = "Library integrity scan",
            filesFound = active.size,
            totalBytes = total,
            status = "Verified"
        )
        db.scanHistoryDao().insert(record)
        StorageScanRecord(0L, record.scannedAt, record.sourceLabel, record.filesFound, record.totalBytes, record.status)
    }

    suspend fun toggleFavorite(id: String) = withContext(Dispatchers.IO) {
        db.fileDao().toggleFavorite(id)
    }

    suspend fun recordOpened(id: String, durationMs: Long = 0L) = withContext(Dispatchers.IO) {
        db.fileDao().recordOpened(id, System.currentTimeMillis(), durationMs)
    }

    suspend fun saveResumePosition(id: String, positionMs: Long) = withContext(Dispatchers.IO) {
        db.fileDao().updateResumePosition(id, positionMs.coerceAtLeast(0L))
    }

    suspend fun renameItem(id: String, newName: String) = withContext(Dispatchers.IO) {
        val target = db.fileDao().getById(id) ?: return@withContext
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
        val active = db.fileDao().getAllActiveOnce()
        if (active.any { it.id != id && it.name.equals(resolvedName, ignoreCase = true) }) {
            throw IllegalArgumentException("A file with that name already exists in the library.")
        }
        db.fileDao().rename(id, resolvedName)
    }

    suspend fun createFolder(name: String, parentId: String = ROOT_FOLDER_ID) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid folder name.")
        }
        val folders = db.folderDao().getAllOnce()
        if (folders.none { it.id == parentId }) {
            throw IllegalArgumentException("Choose a folder that still exists.")
        }
        if (folders.any { it.parentId == parentId && it.name.equals(trimmed, ignoreCase = true) }) {
            throw IllegalArgumentException("A folder with that name already exists.")
        }
        db.folderDao().upsert(
            FolderEntity(
                id = newId("folder"),
                name = trimmed,
                parentId = parentId,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun renameFolder(id: String, newName: String) = withContext(Dispatchers.IO) {
        if (id == ROOT_FOLDER_ID) throw IllegalArgumentException("The Library folder cannot be renamed.")
        val folders = db.folderDao().getAllOnce()
        val target = folders.find { it.id == id } ?: return@withContext
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            throw IllegalArgumentException("Enter a valid folder name.")
        }
        if (folders.any { it.id != id && it.parentId == target.parentId && it.name.equals(trimmed, ignoreCase = true) }) {
            throw IllegalArgumentException("A folder with that name already exists.")
        }
        db.folderDao().rename(id, trimmed)
    }

    suspend fun deleteFolder(id: String) = withContext(Dispatchers.IO) {
        if (id == ROOT_FOLDER_ID) return@withContext
        val folders = db.folderDao().getAllOnce()
        val target = folders.find { it.id == id } ?: return@withContext
        val parentId = target.parentId?.takeIf { pid -> folders.any { it.id == pid } } ?: ROOT_FOLDER_ID
        val remaining = folders.filterNot { it.id == id }.map { LibraryFolder(it.id, it.name, it.parentId, it.createdAt) }.toMutableList()
        for (i in remaining.indices) {
            if (remaining[i].parentId == id) {
                val resolvedName = availableFolderName(remaining[i].name, parentId, remaining[i].id, remaining)
                remaining[i] = remaining[i].copy(name = resolvedName, parentId = parentId)
            }
        }
        db.folderDao().upsertAll(remaining.map { FolderEntity(it.id, it.name, it.parentId, it.createdAt) })
        db.fileDao().reparentFolderFiles(id, parentId)
        db.folderDao().deleteById(id)
    }

    suspend fun moveItems(ids: Set<String>, folderId: String) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        val folders = db.folderDao().getAllOnce()
        if (folders.none { it.id == folderId }) {
            throw IllegalArgumentException("Choose a folder that still exists.")
        }
        db.fileDao().moveToFolder(ids.toList(), folderId)
    }

    suspend fun duplicateItem(id: String) = withContext(Dispatchers.IO) {
        val source = db.fileDao().getById(id) ?: return@withContext
        if (!source.externalUri.isNullOrBlank()) {
            throw IllegalStateException("External folder links cannot be duplicated here.")
        }
        val newItemId = newId("copy")
        val ext = source.storedName.substringAfterLast('.', "bin")
        val storedName = "$newItemId.$ext"
        val sizeBytes = storage.copyMediaFile(source.storedName, storedName)
        db.fileDao().upsert(
            source.copy(
                id = newItemId,
                name = copyName(source.name),
                storedName = storedName,
                sizeBytes = sizeBytes,
                favorite = false,
                resumeMs = 0L,
                lastPlayedAt = null,
                addedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun moveToTrash(ids: Set<String>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        db.fileDao().moveToTrash(ids.toList(), System.currentTimeMillis())
    }

    suspend fun restoreFromTrash(ids: Set<String>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        db.fileDao().restoreFromTrash(ids.toList(), ROOT_FOLDER_ID)
    }

    suspend fun permanentlyDeleteItems(ids: Set<String>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        val all = db.fileDao().getAllActiveOnce() + db.fileDao().getAllTrashedOnce()
        val toRemove = all.filter { it.id in ids }
        for (entity in toRemove) {
            if (entity.externalUri.isNullOrBlank()) {
                storage.deleteMediaFile(entity.storedName, entity.thumbnailPath)
            }
        }
        db.fileDao().deleteByIds(ids.toList())
    }

    suspend fun emptyTrash() = withContext(Dispatchers.IO) {
        val trashed = db.fileDao().getAllTrashedOnce()
        permanentlyDeleteItems(trashed.map { it.id }.toSet())
    }

    suspend fun createPlaylist(name: String, initialItemIds: List<String> = emptyList()) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("Enter a playlist name.")
        val plId = newId("pl")
        db.playlistDao().createPlaylistWithItems(
            PlaylistEntity(id = plId, name = trimmed, createdAt = System.currentTimeMillis()),
            initialItemIds
        )
    }

    suspend fun addToPlaylist(playlistId: String, itemId: String) = withContext(Dispatchers.IO) {
        val nextOrder = db.playlistDao().maxSortOrder(playlistId) + 1
        db.playlistDao().upsertPlaylistItems(
            listOf(PlaylistItemEntity(playlistId = playlistId, fileId = itemId, sortOrder = nextOrder))
        )
    }

    suspend fun removeFromPlaylist(playlistId: String, itemId: String) = withContext(Dispatchers.IO) {
        db.playlistDao().removeItem(playlistId, itemId)
    }

    suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        db.playlistDao().deletePlaylist(playlistId)
    }

    private fun collectTreeMediaUris(
        dir: DocumentFile,
        depth: Int,
        counter: IntArray,
        out: MutableList<Uri>
    ) {
        if (depth > MAX_FOLDER_DEPTH) throw IllegalStateException("The selected folder tree is too deep.")
        for (entry in dir.listFiles()) {
            counter[0]++
            if (counter[0] > MAX_FOLDER_ENTRIES) throw IllegalStateException("The selected folder contains too many entries.")
            if (entry.isDirectory) {
                collectTreeMediaUris(entry, depth + 1, counter, out)
            } else if (entry.isFile) {
                val name = entry.name ?: continue
                if (mediaKindForName(name) != null) out.add(entry.uri)
            }
        }
    }

    private fun collectTreeMediaDocs(
        dir: DocumentFile,
        depth: Int,
        counter: IntArray,
        out: MutableList<DocumentFile>
    ) {
        if (depth > MAX_FOLDER_DEPTH) throw IllegalStateException("The selected folder tree is too deep.")
        for (entry in dir.listFiles()) {
            counter[0]++
            if (counter[0] > MAX_FOLDER_ENTRIES) throw IllegalStateException("The selected folder contains too many entries.")
            if (entry.isDirectory) {
                collectTreeMediaDocs(entry, depth + 1, counter, out)
            } else if (entry.isFile) {
                val name = entry.name ?: continue
                if (mediaKindForName(name) != null) out.add(entry)
            }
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
                it.id != excludingId && it.parentId == parentId && it.name.equals(candidate, ignoreCase = true)
            }
        ) {
            candidate = "$name ($suffix)"
            suffix++
        }
        return candidate
    }

    private fun FileEntity.toDomain(): MediaItem {
        val parsedKind = kind?.let { runCatching { MediaKind.valueOf(it) }.getOrNull() }
        val parsedCat = runCatching { FileCategory.valueOf(category) }.getOrDefault(fileCategoryForName(name))
        return MediaItem(
            id = id,
            name = name,
            storedName = storedName,
            kind = parsedKind,
            category = parsedCat,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            folderId = folderId,
            favorite = favorite,
            lastPlayedAt = lastPlayedAt,
            resumeMs = resumeMs,
            addedAt = addedAt,
            externalUri = externalUri,
            sourceTreeUri = sourceTreeUri,
            contentHash = contentHash,
            thumbnailPath = thumbnailPath,
            isTrashed = isTrashed,
            trashedAt = trashedAt,
            originalFolderId = originalFolderId
        )
    }

    private fun newId(prefix: String): String =
        "${prefix}_${System.currentTimeMillis().toString(36)}_${UUID.randomUUID().toString().take(6)}"

    private data class Tuple5<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)

    companion object {
        private const val PREF_THEME_KEY = "theme_mode"
        private const val MAX_FOLDER_DEPTH = 64
        private const val MAX_FOLDER_ENTRIES = 20_000
    }
}
