package com.example.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import com.example.model.DeviceDirectoryNode
import com.example.model.DeviceFileUserState
import com.example.model.DeviceScanProgress
import com.example.model.DiscoveredFileRecord
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.model.sortFileEntries
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

@Serializable
data class DiscoveredIndexPayload(
    val lastScanAt: Long = 0L,
    val records: List<DiscoveredFileRecord> = emptyList()
)

data class DeviceDirectoryListing(
    val directory: File,
    val nodes: List<DeviceDirectoryNode>,
    val isRestricted: Boolean = false,
    val errorMessage: String? = null
)

data class DeviceScanOutput(
    val entries: List<FileEntry>,
    val skippedRestrictedCount: Int,
    val unreadableFilesCount: Int,
    val scannedDirectories: Int,
    val isIncremental: Boolean,
    val reusedCount: Int,
    val addedOrModifiedCount: Int,
    val removedCount: Int,
    val completedAt: Long
)

data class FileOperationBatchResult(
    val succeededCount: Int,
    val errors: List<String> = emptyList()
)

class DeviceStorageScanner(
    private val context: Context,
    private val storage: MediaStorage,
    private val rootsProvider: () -> List<File> = { defaultSharedRoots(context) }
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val indexCacheFile: File
        get() = File(context.filesDir, INDEX_FILE_NAME)

    fun accessibleRoots(): List<File> {
        val configuredRoots = try {
            rootsProvider()
        } catch (_: Exception) {
            emptyList()
        }
        return accessibleRoots(configuredRoots)
    }

    private fun accessibleRoots(configuredRoots: List<File>): List<File> {
        return configuredRoots
            .mapNotNull { dir ->
                try {
                    if (dir.exists() && dir.isDirectory && dir.canRead()) {
                        File(dir.canonicalPath)
                    } else null
                } catch (_: Exception) {
                    null
                }
            }
            .distinctBy { it.path }
    }

    fun primaryRootOrNull(): File? = accessibleRoots().firstOrNull()

    fun loadCachedIndexEntries(userStates: Map<String, DeviceFileUserState> = emptyMap()): List<FileEntry> {
        val payload = readIndexPayload() ?: return emptyList()
        if (payload.records.isEmpty()) return emptyList()
        val seen = HashSet<String>(payload.records.size)
        return payload.records.mapNotNull { rec ->
            if (!seen.add(rec.canonicalPath)) return@mapNotNull null
            recordToEntry(rec, userStates[rec.canonicalPath])
        }
    }

    suspend fun scanAllAccessible(
        userStates: Map<String, DeviceFileUserState> = emptyMap(),
        onProgress: (DeviceScanProgress) -> Unit = {}
    ): DeviceScanOutput = withContext(Dispatchers.IO) {
        val prevPayload = readIndexPayload()
        val prevMap = prevPayload?.records?.associateBy { it.canonicalPath }.orEmpty()
        val isIncremental = prevMap.isNotEmpty()

        // Take one stable snapshot so root availability and scan-completeness
        // decisions refer to the exact same configured roots.
        val configuredRoots = try {
            rootsProvider()
        } catch (_: Exception) {
            emptyList()
        }
        val configuredRootCount = configuredRoots
            .map { root ->
                try {
                    root.canonicalPath
                } catch (_: Exception) {
                    root.absolutePath
                }
            }
            .distinct()
            .size
        val roots = accessibleRoots(configuredRoots)
        val visitedDirs = HashSet<String>()
        val queue = ArrayDeque<Pair<File, Int>>()
        roots.forEach { queue.addLast(it to 0) }

        val discoveredMap = LinkedHashMap<String, DiscoveredFileRecord>()
        var scannedDirs = 0
        var skippedRestricted = 0
        var unreadableFiles = 0
        var reusedCount = 0
        var addedOrModifiedCount = 0
        var lastEmitMs = 0L

        fun emitProgress(currentDir: String, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (force || now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS) {
                lastEmitMs = now
                onProgress(
                    DeviceScanProgress(
                        isScanning = true,
                        scannedDirectories = scannedDirs,
                        discoveredFilesCount = discoveredMap.size,
                        skippedRestrictedCount = skippedRestricted,
                        unreadableFilesCount = unreadableFiles,
                        currentDirectory = currentDir,
                        isIncremental = isIncremental
                    )
                )
            }
        }

        try {
            emitProgress(roots.firstOrNull()?.name ?: "Storage", force = true)

            while (queue.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val (dir, depth) = queue.removeFirst()
                if (depth > MAX_SCAN_DEPTH) continue

                val canonicalDir = try {
                    dir.canonicalPath
                } catch (_: Exception) {
                    unreadableFiles++
                    continue
                }

                if (storage.isSystemRestrictedPath(canonicalDir)) {
                    skippedRestricted++
                    continue
                }
                if (!dir.canRead()) {
                    unreadableFiles++
                    continue
                }
                if (!visitedDirs.add(canonicalDir)) {
                    continue
                }

                scannedDirs++
                emitProgress(dir.name.ifBlank { canonicalDir })

                val children = try {
                    dir.listFiles()
                } catch (_: SecurityException) {
                    null
                } catch (_: Exception) {
                    null
                }

                if (children == null) {
                    unreadableFiles++
                    continue
                }

                for (child in children) {
                    currentCoroutineContext().ensureActive()
                    if (child.isDirectory) {
                        val childCanonical = try {
                            child.canonicalPath
                        } catch (_: Exception) {
                            unreadableFiles++
                            continue
                        }
                        if (storage.isSystemRestrictedPath(childCanonical)) {
                            skippedRestricted++
                        } else if (!child.canRead()) {
                            unreadableFiles++
                        } else if (childCanonical !in visitedDirs) {
                            queue.addLast(child to (depth + 1))
                        }
                    } else if (child.isFile) {
                        val name = child.name
                        if (name.isBlank() || name.endsWith(".tmp")) continue
                        if (!child.canRead()) {
                            unreadableFiles++
                            continue
                        }
                        val canonicalFile = try {
                            child.canonicalPath
                        } catch (_: Exception) {
                            unreadableFiles++
                            continue
                        }
                        if (storage.isSystemRestrictedPath(canonicalFile)) {
                            skippedRestricted++
                            continue
                        }
                        if (discoveredMap.containsKey(canonicalFile)) continue

                        val size = try {
                            child.length().coerceAtLeast(0L)
                        } catch (_: Exception) {
                            0L
                        }
                        val modified = try {
                            child.lastModified().coerceAtLeast(0L)
                        } catch (_: Exception) {
                            0L
                        }

                        val cached = prevMap[canonicalFile]
                        val record = if (cached != null &&
                            cached.sizeBytes == size &&
                            cached.modifiedAt == modified
                        ) {
                            reusedCount++
                            cached
                        } else {
                            addedOrModifiedCount++
                            val info = FileTypeRegistry.classify(name)
                            DiscoveredFileRecord(
                                canonicalPath = canonicalFile,
                                name = name,
                                sizeBytes = size,
                                modifiedAt = modified,
                                category = info.category,
                                mimeType = info.mimeType,
                                isInDownloads = isPathInDownloads(canonicalFile)
                            )
                        }
                        discoveredMap[canonicalFile] = record
                    }
                }
            }

            val completedAt = System.currentTimeMillis()
            // Never interpret an incomplete scan as proof that cached files were deleted.
            // A missing/unreadable storage root or directory can temporarily hide valid files.
            val scanComplete = roots.isNotEmpty() &&
                configuredRootCount <= roots.size &&
                unreadableFiles == 0
            val recordsByPath = LinkedHashMap(discoveredMap)
            if (!scanComplete) {
                prevMap.forEach { (path, record) ->
                    recordsByPath.putIfAbsent(path, record)
                }
            }
            val records = recordsByPath.values.toList()
            val removedCount = if (scanComplete) {
                (prevMap.keys - discoveredMap.keys).size
            } else {
                0
            }

            saveIndexPayload(DiscoveredIndexPayload(lastScanAt = completedAt, records = records))

            val entries = records.map { rec ->
                recordToEntry(rec, userStates[rec.canonicalPath])
            }

            onProgress(
                DeviceScanProgress(
                    isScanning = false,
                    scannedDirectories = scannedDirs,
                    discoveredFilesCount = entries.size,
                    skippedRestrictedCount = skippedRestricted,
                    unreadableFilesCount = unreadableFiles,
                    currentDirectory = "",
                    isIncremental = isIncremental,
                    lastCompletedAt = completedAt
                )
            )

            DeviceScanOutput(
                entries = entries,
                skippedRestrictedCount = skippedRestricted,
                unreadableFilesCount = unreadableFiles,
                scannedDirectories = scannedDirs,
                isIncremental = isIncremental,
                reusedCount = reusedCount,
                addedOrModifiedCount = addedOrModifiedCount,
                removedCount = removedCount,
                completedAt = completedAt
            )
        } catch (ce: CancellationException) {
            onProgress(
                DeviceScanProgress(
                    isScanning = false,
                    scannedDirectories = scannedDirs,
                    discoveredFilesCount = discoveredMap.size,
                    skippedRestrictedCount = skippedRestricted,
                    unreadableFilesCount = unreadableFiles,
                    cancelled = true
                )
            )
            throw ce
        }
    }

    suspend fun listDirectory(
        dir: File,
        sortField: SortField = SortField.NAME,
        sortDirection: SortDirection = SortDirection.ASC,
        userStates: Map<String, DeviceFileUserState> = emptyMap()
    ): DeviceDirectoryListing = withContext(Dispatchers.IO) {
        val canonicalDir = try {
            dir.canonicalPath
        } catch (_: Exception) {
            return@withContext DeviceDirectoryListing(
                directory = dir,
                nodes = emptyList(),
                errorMessage = "Folder path could not be resolved."
            )
        }
        if (storage.isSystemRestrictedPath(canonicalDir)) {
            return@withContext DeviceDirectoryListing(
                directory = dir,
                nodes = emptyList(),
                isRestricted = true,
                errorMessage = "Protected by Android scoped storage restrictions."
            )
        }
        if (!dir.exists() || !dir.isDirectory) {
            return@withContext DeviceDirectoryListing(
                directory = dir,
                nodes = emptyList(),
                errorMessage = "Folder does not exist."
            )
        }
        if (!dir.canRead()) {
            return@withContext DeviceDirectoryListing(
                directory = dir,
                nodes = emptyList(),
                isRestricted = true,
                errorMessage = "Read access denied for this folder."
            )
        }

        val rawChildren = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            return@withContext DeviceDirectoryListing(
                directory = dir,
                nodes = emptyList(),
                isRestricted = true,
                errorMessage = "Android security policy blocks listing this directory."
            )
        } catch (e: Exception) {
            return@withContext DeviceDirectoryListing(
                directory = dir,
                nodes = emptyList(),
                errorMessage = e.message ?: "Failed to read directory."
            )
        } ?: return@withContext DeviceDirectoryListing(
            directory = dir,
            nodes = emptyList(),
            isRestricted = true,
            errorMessage = "Folder could not be listed."
        )

        val dirNodes = mutableListOf<DeviceDirectoryNode>()
        val fileEntries = mutableListOf<FileEntry>()
        val fileMap = HashMap<String, DeviceDirectoryNode>()

        for (child in rawChildren) {
            currentCoroutineContext().ensureActive()
            val name = child.name
            if (name.isBlank()) continue
            val canonical = try {
                child.canonicalPath
            } catch (_: Exception) {
                continue
            }
            if (child.isDirectory) {
                val restricted = storage.isSystemRestrictedPath(canonical) || !child.canRead()
                val childCount = if (restricted) null else try {
                    child.list()?.size
                } catch (_: Exception) {
                    null
                }
                dirNodes.add(
                    DeviceDirectoryNode(
                        path = canonical,
                        name = name,
                        isDirectory = true,
                        sizeBytes = 0L,
                        modifiedAt = child.lastModified().coerceAtLeast(0L),
                        childCount = childCount,
                        entry = null,
                        isRestricted = restricted,
                        isReadable = !restricted,
                        isWritable = !restricted && child.canWrite()
                    )
                )
            } else if (child.isFile) {
                val info = FileTypeRegistry.classify(name)
                val size = child.length().coerceAtLeast(0L)
                val mod = child.lastModified().coerceAtLeast(0L)
                val rec = DiscoveredFileRecord(
                    canonicalPath = canonical,
                    name = name,
                    sizeBytes = size,
                    modifiedAt = mod,
                    category = info.category,
                    mimeType = info.mimeType,
                    isInDownloads = isPathInDownloads(canonical)
                )
                val entry = recordToEntry(rec, userStates[canonical])
                fileEntries.add(entry)
                fileMap[canonical] = DeviceDirectoryNode(
                    path = canonical,
                    name = name,
                    isDirectory = false,
                    sizeBytes = size,
                    modifiedAt = mod,
                    entry = entry,
                    isRestricted = false,
                    isReadable = child.canRead(),
                    isWritable = child.canWrite()
                )
            }
        }

        val sortedDirs = when (sortField) {
            SortField.DATE_MODIFIED -> dirNodes.sortedBy { it.modifiedAt }
            else -> dirNodes.sortedBy { it.name.lowercase(Locale.ROOT) }
        }.let { if (sortDirection == SortDirection.DESC && sortField == SortField.DATE_MODIFIED) it.reversed() else it }

        val sortedFiles = sortFileEntries(fileEntries, sortField, sortDirection).mapNotNull { entry ->
            entry.deviceFilePath?.let { fileMap[it] }
        }

        DeviceDirectoryListing(
            directory = dir,
            nodes = sortedDirs + sortedFiles
        )
    }

    suspend fun createFolder(parentDir: File, name: String): File = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\') || trimmed == "." || trimmed == "..") {
            throw IllegalArgumentException("Enter a valid folder name.")
        }
        val parentCanonical = parentDir.canonicalPath
        if (storage.isSystemRestrictedPath(parentCanonical)) {
            throw SecurityException("Cannot create folders inside protected Android system directories.")
        }
        if (!parentDir.exists() || !parentDir.canWrite()) {
            throw SecurityException("Write permission is required for this folder.")
        }
        val target = File(parentDir, trimmed)
        val targetCanonical = target.canonicalPath
        if (!targetCanonical.startsWith("$parentCanonical${File.separator}")) {
            throw SecurityException("Invalid target folder path.")
        }
        if (target.exists()) {
            throw IllegalArgumentException("A file or folder named \"$trimmed\" already exists.")
        }
        if (!target.mkdir()) {
            throw IllegalStateException("Could not create folder \"$trimmed\".")
        }
        AtomicFileOps.notifyMediaScanner(context, listOf(targetCanonical))
        target
    }

    suspend fun renameFileOrDir(target: File, newName: String): File = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\') || trimmed == "." || trimmed == "..") {
            throw IllegalArgumentException("Enter a valid name.")
        }
        val parent = target.parentFile ?: throw IllegalStateException("Item has no parent directory.")
        val targetCanonical = target.canonicalPath
        if (storage.isSystemRestrictedPath(targetCanonical)) {
            throw SecurityException("Protected Android system items cannot be modified.")
        }
        val resolvedName = if (target.isFile) {
            val ext = target.name.substringAfterLast('.', "")
            if (ext.isNotEmpty() && !trimmed.lowercase(Locale.ROOT).endsWith(".${ext.lowercase(Locale.ROOT)}")) {
                "$trimmed.$ext"
            } else {
                trimmed
            }
        } else {
            trimmed
        }
        val dest = File(parent, resolvedName)
        if (dest.exists() && !dest.canonicalPath.equals(targetCanonical, ignoreCase = false)) {
            throw IllegalArgumentException("An item named \"$resolvedName\" already exists here.")
        }
        if (!target.renameTo(dest)) {
            throw IllegalStateException("Android denied renaming \"${target.name}\".")
        }
        val renamedFile = File(dest.canonicalPath)
        AtomicFileOps.notifyMediaScanner(context, listOf(targetCanonical, renamedFile.path))
        renamedFile
    }

    suspend fun copyFiles(sources: List<File>, destDir: File): FileOperationBatchResult = withContext(Dispatchers.IO) {
        val destCanonical = destDir.canonicalPath
        if (storage.isSystemRestrictedPath(destCanonical) || !destDir.exists() || !destDir.isDirectory || !destDir.canWrite()) {
            return@withContext FileOperationBatchResult(0, listOf("Destination folder is not writable."))
        }
        var succeeded = 0
        val errors = mutableListOf<String>()
        val changedPaths = mutableListOf<String>()
        for (src in sources) {
            currentCoroutineContext().ensureActive()
            try {
                val srcCanonical = src.canonicalPath
                if (storage.isSystemRestrictedPath(srcCanonical) || !src.exists() || !src.canRead()) {
                    errors.add("${src.name}: access denied or missing")
                    continue
                }
                if (src.isDirectory && (destCanonical == srcCanonical || destCanonical.startsWith("$srcCanonical${File.separator}"))) {
                    errors.add("${src.name}: cannot copy folder into itself")
                    continue
                }
                val destName = availableChildName(destDir, src.name)
                val destTarget = File(destDir, destName)
                try {
                    if (src.isDirectory) {
                        copyDirectoryRecursive(src, destTarget)
                    } else {
                        copySingleFileStream(src, destTarget)
                    }
                } catch (ce: CancellationException) {
                    destTarget.deleteRecursively()
                    throw ce
                } catch (e: Exception) {
                    destTarget.deleteRecursively()
                    throw e
                }
                changedPaths.add(destTarget.canonicalPath)
                succeeded++
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                errors.add("${src.name}: ${e.message ?: "copy failed"}")
            }
        }
        AtomicFileOps.notifyMediaScanner(context, changedPaths)
        FileOperationBatchResult(succeeded, errors)
    }

    suspend fun moveFiles(sources: List<File>, destDir: File): FileOperationBatchResult = withContext(Dispatchers.IO) {
        val destCanonical = destDir.canonicalPath
        if (storage.isSystemRestrictedPath(destCanonical) || !destDir.exists() || !destDir.isDirectory || !destDir.canWrite()) {
            return@withContext FileOperationBatchResult(0, listOf("Destination folder is not writable."))
        }
        var succeeded = 0
        val errors = mutableListOf<String>()
        val changedPaths = mutableListOf<String>()
        for (src in sources) {
            currentCoroutineContext().ensureActive()
            try {
                val srcCanonical = src.canonicalPath
                if (storage.isSystemRestrictedPath(srcCanonical) || !src.exists()) {
                    errors.add("${src.name}: unavailable")
                    continue
                }
                if (src.parentFile?.canonicalPath == destCanonical) {
                    succeeded++
                    continue
                }
                if (src.isDirectory && (destCanonical == srcCanonical || destCanonical.startsWith("$srcCanonical${File.separator}"))) {
                    errors.add("${src.name}: cannot move folder into itself")
                    continue
                }
                val destName = availableChildName(destDir, src.name)
                val destTarget = File(destDir, destName)
                if (src.renameTo(destTarget)) {
                    changedPaths.add(srcCanonical)
                    changedPaths.add(destTarget.canonicalPath)
                    succeeded++
                    continue
                }
                if (src.isDirectory) {
                    try {
                        copyDirectoryRecursive(src, destTarget)
                    } catch (ce: CancellationException) {
                        destTarget.deleteRecursively()
                        throw ce
                    } catch (e: Exception) {
                        destTarget.deleteRecursively()
                        throw e
                    }
                    if (!src.deleteRecursively()) {
                        destTarget.deleteRecursively()
                        errors.add("${src.name}: could not remove original folder")
                        continue
                    }
                    changedPaths.add(srcCanonical)
                    changedPaths.add(destTarget.canonicalPath)
                } else {
                    val expectedSize = src.length()
                    copySingleFileStream(src, destTarget)
                    if (destTarget.length() != expectedSize) {
                        destTarget.delete()
                        errors.add("${src.name}: verification failed after copy")
                        continue
                    }
                    if (!src.delete()) {
                        destTarget.delete()
                        errors.add("${src.name}: could not remove original file")
                        continue
                    }
                    changedPaths.add(srcCanonical)
                    changedPaths.add(destTarget.canonicalPath)
                }
                succeeded++
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                errors.add("${src.name}: ${e.message ?: "move failed"}")
            }
        }
        AtomicFileOps.notifyMediaScanner(context, changedPaths)
        FileOperationBatchResult(succeeded, errors)
    }

    suspend fun deleteFiles(targets: List<File>): FileOperationBatchResult = withContext(Dispatchers.IO) {
        var succeeded = 0
        val errors = mutableListOf<String>()
        val deletedPaths = mutableListOf<String>()
        for (target in targets) {
            currentCoroutineContext().ensureActive()
            try {
                val canonical = target.canonicalPath
                if (storage.isSystemRestrictedPath(canonical)) {
                    errors.add("${target.name}: protected by Android")
                    continue
                }
                val deleted = if (target.isDirectory) target.deleteRecursively() else target.delete()
                if (deleted) {
                    deletedPaths.add(canonical)
                    succeeded++
                } else {
                    errors.add("${target.name}: deletion denied or file is in use")
                }
            } catch (e: Exception) {
                errors.add("${target.name}: ${e.message ?: "delete failed"}")
            }
        }
        AtomicFileOps.notifyMediaScanner(context, deletedPaths)
        FileOperationBatchResult(succeeded, errors)
    }

    private fun copySingleFileStream(src: File, dest: File) {
        val temp = File(dest.parentFile, ".${dest.name}.tmp")
        try {
            FileInputStream(src).use { input ->
                FileOutputStream(temp).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                    }
                    output.fd.sync()
                }
            }
            AtomicFileOps.replaceTargetWithTemp(temp, dest)
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    private suspend fun copyDirectoryRecursive(srcDir: File, destDir: File) {
        currentCoroutineContext().ensureActive()
        if (srcDir.canonicalPath != srcDir.absoluteFile.path) {
            throw SecurityException("Symbolic-link folders are not copied: ${srcDir.name}.")
        }
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw IllegalStateException("Cannot create destination folder ${destDir.name}.")
        }
        val children = srcDir.listFiles()
            ?: throw IllegalStateException("Cannot read every item inside folder ${srcDir.name}.")
        for (child in children) {
            currentCoroutineContext().ensureActive()
            val childCanonical = child.canonicalPath
            if (childCanonical != child.absoluteFile.path) {
                throw SecurityException("Symbolic links are not copied: ${child.name}.")
            }
            if (storage.isSystemRestrictedPath(childCanonical) || !child.canRead()) {
                throw SecurityException("Cannot safely copy inaccessible item: ${child.name}.")
            }
            val childDest = File(destDir, child.name)
            when {
                child.isDirectory -> copyDirectoryRecursive(child, childDest)
                child.isFile -> copySingleFileStream(child, childDest)
                else -> throw IllegalStateException("Unsupported filesystem item: ${child.name}.")
            }
        }
    }

    private fun availableChildName(dir: File, desired: String): String {
        val existing = dir.list()?.map { it.lowercase(Locale.ROOT) }?.toHashSet() ?: emptySet()
        if (desired.lowercase(Locale.ROOT) !in existing) return desired
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var suffix = 2
        while (true) {
            val candidate = "$base ($suffix)$ext"
            if (candidate.lowercase(Locale.ROOT) !in existing) return candidate
            suffix++
        }
    }

    fun recordToEntry(
        rec: DiscoveredFileRecord,
        userState: DeviceFileUserState?
    ): FileEntry {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(rec.canonicalPath.toByteArray(Charsets.UTF_8))
        val hex = digest.take(16).joinToString("") { "%02x".format(it) }
        val id = "$DEVICE_ID_PREFIX$hex"
        return FileEntry(
            id = id,
            name = rec.name,
            storedName = "",
            category = rec.category,
            mimeType = rec.mimeType,
            sizeBytes = rec.sizeBytes,
            durationMs = userState?.durationMs ?: 0L,
            folderId = DEVICE_FOLDER_ID,
            favorite = userState?.favorite ?: false,
            lastOpenedAt = userState?.lastOpenedAt,
            resumeMs = userState?.resumeMs ?: 0L,
            addedAt = rec.modifiedAt,
            createdAt = rec.modifiedAt,
            modifiedAt = rec.modifiedAt,
            contentHash = userState?.contentHash,
            lastPdfPage = userState?.lastPdfPage ?: 0,
            pdfBookmarks = userState?.pdfBookmarks ?: emptyList(),
            deviceFilePath = rec.canonicalPath,
            isInDownloads = rec.isInDownloads
        )
    }

    private fun isPathInDownloads(canonicalPath: String): Boolean {
        val lower = canonicalPath.replace('\\', '/').lowercase(Locale.ROOT)
        return lower.contains("/download/") || lower.contains("/downloads/")
    }

    private fun readIndexPayload(): DiscoveredIndexPayload? {
        return try {
            val raw = AtomicFileOps.readTextWithBackupFallback(indexCacheFile) ?: return null
            json.decodeFromString<DiscoveredIndexPayload>(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun saveIndexPayload(payload: DiscoveredIndexPayload) {
        try {
            AtomicFileOps.writeTextAtomically(indexCacheFile, json.encodeToString(payload))
        } catch (_: Exception) {
        }
    }

    fun replacePathInIndex(oldPath: String, newFile: File) {
        val prev = readIndexPayload() ?: return
        val newCanonical = try {
            newFile.canonicalPath
        } catch (_: Exception) {
            return
        }
        val info = FileTypeRegistry.classify(newFile.name)
        val newRecord = DiscoveredFileRecord(
            canonicalPath = newCanonical,
            name = newFile.name,
            sizeBytes = newFile.length().coerceAtLeast(0L),
            modifiedAt = newFile.lastModified().coerceAtLeast(0L),
            category = info.category,
            mimeType = info.mimeType,
            isInDownloads = isPathInDownloads(newCanonical)
        )
        val updated = prev.records.filterNot { it.canonicalPath == oldPath || it.canonicalPath == newCanonical } + newRecord
        saveIndexPayload(prev.copy(records = updated))
    }

    fun removePathsFromIndex(paths: Set<String>) {
        if (paths.isEmpty()) return
        val prev = readIndexPayload() ?: return
        val updated = prev.records.filterNot { it.canonicalPath in paths }
        if (updated.size != prev.records.size) {
            saveIndexPayload(prev.copy(records = updated))
        }
    }

    fun clearIndexCache() {
        try {
            indexCacheFile.delete()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val DEVICE_FOLDER_ID = "device-shared-root"
        const val DEVICE_ID_PREFIX = "dev_"
        private const val INDEX_FILE_NAME = "pd_device_index_v1.json"
        private const val MAX_SCAN_DEPTH = 48
        private const val PROGRESS_EMIT_INTERVAL_MS = 160L

        fun defaultSharedRoots(context: Context): List<File> {
            val roots = linkedSetOf<File>()
            try {
                @Suppress("DEPRECATION")
                val primary = Environment.getExternalStorageDirectory()
                if (primary != null && primary.exists() && primary.canRead()) {
                    roots.add(primary)
                }
            } catch (_: Exception) {
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                    sm?.storageVolumes?.forEach { vol ->
                        val dir = vol.directory
                        if (dir != null && dir.exists() && dir.canRead()) {
                            roots.add(dir)
                        }
                    }
                } catch (_: Exception) {
                }
            }
            return roots.toList()
        }
    }
}
