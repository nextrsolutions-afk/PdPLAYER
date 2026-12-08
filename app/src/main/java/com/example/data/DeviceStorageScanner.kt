package com.example.data

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.storage.StorageManager
import android.provider.MediaStore
import com.example.model.DeviceDirectoryNode
import com.example.model.DeviceScanState
import com.example.model.DeviceStorageIndexStats
import com.example.model.DocumentSubType
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.ROOT_FOLDER_ID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class DirectoryListingResult(
    val currentPath: String,
    val isProtectedBlocked: Boolean,
    val protectedReason: String? = null,
    val directories: List<DeviceDirectoryNode> = emptyList(),
    val files: List<FileEntry> = emptyList()
)

class DeviceStorageScanner(
    private val context: Context,
    private val index: DeviceFileIndex,
    private val rootsProvider: () -> List<File> = { defaultStorageRoots(context) }
) {

    private var contentObserver: ContentObserver? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var debounceRunnable: Runnable? = null

    fun availableRoots(): List<File> {
        return rootsProvider()
            .filter { it.exists() && it.isDirectory && it.canRead() }
            .distinctBy { file -> runCatching { file.canonicalPath }.getOrElse { file.absolutePath } }
    }

    suspend fun scanAll(
        incremental: Boolean = true,
        onProgress: (DeviceScanState) -> Unit = {}
    ): DeviceStorageIndexStats = withContext(Dispatchers.IO) {
        val roots = availableRoots()
        val scanToken = System.currentTimeMillis()
        val appPrivatePrefixes = listOfNotNull(
            runCatching { context.filesDir.canonicalPath }.getOrNull(),
            runCatching { context.cacheDir.canonicalPath }.getOrNull()
        )
        val visitedDirs = HashSet<String>()
        val pendingBatch = ArrayList<IndexedFileRecord>(BATCH_SIZE)
        val unchangedPaths = ArrayList<String>(BATCH_SIZE)

        var scannedFiles = 0
        var scannedDirs = 0

        try {
            for (root in roots) {
                currentCoroutineContext().ensureActive()
                val queue = ArrayDeque<File>()
                queue.add(root)

                while (queue.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    val dir = queue.removeFirst()
                    val canonicalDir = runCatching { dir.canonicalPath }.getOrNull() ?: continue
                    if (!visitedDirs.add(canonicalDir)) continue
                    if (isProtectedPath(canonicalDir, appPrivatePrefixes)) continue
                    if (shouldSkipSystemOrCacheDir(dir.name)) continue

                    scannedDirs++
                    if (scannedDirs == 1 || scannedDirs % 15 == 0) {
                        onProgress(
                            DeviceScanState(
                                isScanning = true,
                                scannedFiles = scannedFiles,
                                scannedDirectories = scannedDirs,
                                currentDirectory = dir.name.ifBlank { canonicalDir }
                            )
                        )
                    }

                    val existingSignatures = if (incremental) {
                        index.signaturesInParent(dir.absolutePath)
                    } else {
                        emptyMap()
                    }

                    val children = try {
                        dir.listFiles()
                    } catch (_: SecurityException) {
                        null
                    } catch (_: Exception) {
                        null
                    } ?: continue

                    val isInDownloads = isDownloadsPath(dir.absolutePath)

                    for (child in children) {
                        currentCoroutineContext().ensureActive()
                        try {
                            if (child.isDirectory) {
                                val childCanon = runCatching { child.canonicalPath }.getOrNull() ?: continue
                                if (!isProtectedPath(childCanon, appPrivatePrefixes) &&
                                    !shouldSkipSystemOrCacheDir(child.name) &&
                                    child.canRead()
                                ) {
                                    queue.addLast(child)
                                }
                            } else if (child.isFile && child.canRead()) {
                                val childPath = child.absolutePath
                                val size = child.length().coerceAtLeast(0L)
                                val mod = child.lastModified().coerceAtLeast(0L)
                                scannedFiles++

                                val prev = existingSignatures[childPath]
                                if (incremental && prev != null && prev.first == size && prev.second == mod) {
                                    unchangedPaths.add(childPath)
                                    if (unchangedPaths.size >= BATCH_SIZE) {
                                        index.touchScanTokenForPaths(unchangedPaths, scanToken)
                                        unchangedPaths.clear()
                                    }
                                } else {
                                    val typeInfo = FileTypeRegistry.classify(child.name)
                                    val subType = if (typeInfo.category == FileCategory.DOCUMENT) {
                                        FileTypeRegistry.documentSubTypeOf(child.name)
                                    } else {
                                        DocumentSubType.OTHER
                                    }
                                    pendingBatch.add(
                                        IndexedFileRecord(
                                            id = DeviceFileIndex.deterministicIdForPath(childPath),
                                            filePath = childPath,
                                            parentPath = dir.absolutePath,
                                            name = child.name,
                                            extension = typeInfo.extension,
                                            category = typeInfo.category,
                                            docSubType = subType,
                                            mimeType = typeInfo.mimeType,
                                            sizeBytes = size,
                                            modifiedAt = mod.takeIf { it > 0L } ?: scanToken,
                                            createdAt = mod.takeIf { it > 0L } ?: scanToken,
                                            isDownload = isInDownloads,
                                            scanToken = scanToken
                                        )
                                    )
                                    if (pendingBatch.size >= BATCH_SIZE) {
                                        index.upsertBatch(pendingBatch)
                                        pendingBatch.clear()
                                    }
                                }
                            }
                        } catch (_: SecurityException) {
                            // Gracefully skip unreadable file entries without crashing scan
                        }
                    }
                }
            }

            if (unchangedPaths.isNotEmpty()) {
                index.touchScanTokenForPaths(unchangedPaths, scanToken)
                unchangedPaths.clear()
            }
            if (pendingBatch.isNotEmpty()) {
                index.upsertBatch(pendingBatch)
                pendingBatch.clear()
            }
            for (root in roots) {
                index.pruneMissingUnderRoot(root.absolutePath, scanToken)
            }
        } catch (ce: CancellationException) {
            if (pendingBatch.isNotEmpty()) {
                runCatching { index.upsertBatch(pendingBatch) }
            }
            throw ce
        }

        val stats = index.queryStats()
        onProgress(
            DeviceScanState(
                isScanning = false,
                scannedFiles = scannedFiles,
                scannedDirectories = scannedDirs,
                currentDirectory = "",
                lastScanAt = System.currentTimeMillis(),
                totalIndexedFiles = stats.totalFiles,
                totalIndexedBytes = stats.totalBytes
            )
        )
        stats
    }

    fun listDirectory(dir: File, showHidden: Boolean = false): DirectoryListingResult {
        val appPrivatePrefixes = listOfNotNull(
            runCatching { context.filesDir.canonicalPath }.getOrNull(),
            runCatching { context.cacheDir.canonicalPath }.getOrNull()
        )
        val canon = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
        if (isProtectedPath(canon, appPrivatePrefixes)) {
            return DirectoryListingResult(
                currentPath = dir.absolutePath,
                isProtectedBlocked = true,
                protectedReason = "Android Scoped Storage prevents third-party file managers from reading other apps' private folders (Android/data, Android/obb, and system partitions)."
            )
        }
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) {
            return DirectoryListingResult(
                currentPath = dir.absolutePath,
                isProtectedBlocked = true,
                protectedReason = "This folder is unavailable or unreadable without additional system privileges."
            )
        }

        val children = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        } ?: return DirectoryListingResult(
            currentPath = dir.absolutePath,
            isProtectedBlocked = true,
            protectedReason = "Permission denied when reading ${dir.name}."
        )

        val directories = mutableListOf<DeviceDirectoryNode>()
        val rawFiles = mutableListOf<File>()

        for (child in children) {
            if (!showHidden && child.name.startsWith(".")) continue
            if (child.isDirectory) {
                val childCanon = runCatching { child.canonicalPath }.getOrElse { child.absolutePath }
                val blocked = isProtectedPath(childCanon, appPrivatePrefixes)
                val subChildren = if (!blocked && child.canRead()) {
                    try {
                        child.listFiles()
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
                val fileCount = subChildren?.count { it.isFile && (showHidden || !it.name.startsWith(".")) } ?: 0
                val dirCount = subChildren?.count { it.isDirectory && (showHidden || !it.name.startsWith(".")) } ?: 0
                directories.add(
                    DeviceDirectoryNode(
                        path = child.absolutePath,
                        name = child.name,
                        childFileCount = fileCount,
                        childDirCount = dirCount,
                        modifiedAt = child.lastModified().coerceAtLeast(0L),
                        isProtected = blocked,
                        isReadable = !blocked && child.canRead()
                    )
                )
            } else if (child.isFile) {
                rawFiles.add(child)
            }
        }

        val metaByPath = index.queryMetaForPaths(rawFiles.map { it.absolutePath })
        val isDownloadDir = isDownloadsPath(dir.absolutePath)
        val entries = rawFiles.map { f ->
            val path = f.absolutePath
            val typeInfo = FileTypeRegistry.classify(f.name)
            val mod = f.lastModified().coerceAtLeast(0L)
            val meta = metaByPath[path]
            FileEntry(
                id = DeviceFileIndex.deterministicIdForPath(path),
                name = f.name,
                storedName = "",
                category = typeInfo.category,
                mimeType = typeInfo.mimeType,
                sizeBytes = f.length().coerceAtLeast(0L),
                durationMs = 0L,
                folderId = ROOT_FOLDER_ID,
                favorite = meta?.favorite ?: false,
                lastOpenedAt = meta?.lastOpenedAt,
                resumeMs = meta?.resumeMs ?: 0L,
                addedAt = mod,
                createdAt = mod,
                modifiedAt = mod,
                contentHash = meta?.contentHash,
                lastPdfPage = meta?.lastPdfPage ?: 0,
                pdfBookmarks = meta?.pdfBookmarks ?: emptyList(),
                externalPath = path,
                isDownload = isDownloadDir
            )
        }

        return DirectoryListingResult(
            currentPath = dir.absolutePath,
            isProtectedBlocked = false,
            directories = directories.sortedBy { it.name.lowercase(Locale.ROOT) },
            files = entries
        )
    }

    fun startWatching(onStorageChanged: () -> Unit) {
        if (contentObserver != null) return
        val observer = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scheduleDebouncedCallback(onStorageChanged)
            }
        }
        try {
            context.contentResolver.registerContentObserver(
                MediaStore.Files.getContentUri("external"),
                true,
                observer
            )
            contentObserver = observer
        } catch (_: Exception) {
            // ContentObserver registration may be restricted in constrained test environments
        }
    }

    fun stopWatching() {
        debounceRunnable?.let { mainHandler.removeCallbacks(it) }
        debounceRunnable = null
        contentObserver?.let { obs ->
            runCatching { context.contentResolver.unregisterContentObserver(obs) }
        }
        contentObserver = null
    }

    private fun scheduleDebouncedCallback(onStorageChanged: () -> Unit) {
        debounceRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable { onStorageChanged() }
        debounceRunnable = r
        mainHandler.postDelayed(r, OBSERVER_DEBOUNCE_MS)
    }

    companion object {
        private const val BATCH_SIZE = 250
        private const val OBSERVER_DEBOUNCE_MS = 1800L

        private val PROTECTED_ANDROID_SUBPATHS = listOf(
            "/Android/data",
            "/Android/obb",
            "/Android/sandbox"
        )

        private val BLOCKED_SYSTEM_PREFIXES = listOf(
            "/data/data",
            "/data/user",
            "/data/user_de",
            "/system",
            "/proc",
            "/sys",
            "/dev",
            "/apex",
            "/vendor"
        )

        fun defaultStorageRoots(context: Context): List<File> {
            val roots = mutableListOf<File>()
            try {
                @Suppress("DEPRECATION")
                val primary = Environment.getExternalStorageDirectory()
                if (primary != null && primary.exists()) {
                    roots.add(primary)
                }
            } catch (_: Throwable) {
            }
            try {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                if (sm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    sm.storageVolumes.forEach { vol ->
                        val dir = vol.directory
                        if (dir != null && dir.exists()) {
                            roots.add(dir)
                        }
                    }
                }
            } catch (_: Throwable) {
            }
            return roots.distinctBy { file -> runCatching { file.canonicalPath }.getOrElse { file.absolutePath } }
        }

        fun isDownloadsPath(path: String): Boolean {
            val normalized = path.replace('\\', '/').lowercase(Locale.ROOT)
            return normalized.endsWith("/download") ||
                normalized.endsWith("/downloads") ||
                normalized.contains("/download/") ||
                normalized.contains("/downloads/")
        }

        fun isProtectedPath(canonicalPath: String, appPrivatePrefixes: List<String> = emptyList()): Boolean {
            val normalized = canonicalPath.replace('\\', '/')
            for (priv in appPrivatePrefixes) {
                if (normalized == priv || normalized.startsWith("$priv/")) return true
            }
            for (blocked in BLOCKED_SYSTEM_PREFIXES) {
                if (normalized == blocked || normalized.startsWith("$blocked/")) return true
            }
            for (androidSub in PROTECTED_ANDROID_SUBPATHS) {
                if (normalized.endsWith(androidSub) || normalized.contains("$androidSub/")) return true
            }
            return false
        }

        private fun shouldSkipSystemOrCacheDir(name: String): Boolean {
            return name == ".thumbnails" ||
                name == ".Trash" ||
                name == ".trash" ||
                name == ".trashed" ||
                name == "lost+found"
        }
    }
}
