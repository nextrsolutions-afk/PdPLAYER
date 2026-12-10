package com.example.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.model.FileEntry
import com.example.model.MediaItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

internal object AtomicFileOps {

    fun writeTextAtomically(target: File, content: String) {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val temp = File(parent, "${target.name}.tmp")
        try {
            FileOutputStream(temp).use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            replaceTargetWithTemp(temp, target)
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    fun readTextWithBackupFallback(target: File): String? {
        val backup = backupFileFor(target)
        if (target.exists() && target.length() > 0L) {
            try {
                return target.readText()
            } catch (_: Exception) {
                // Fall back to backup file below
            }
        }
        if (backup.exists() && backup.length() > 0L) {
            return try {
                backup.readText()
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    fun replaceTargetWithTemp(temp: File, target: File) {
        if (!temp.exists()) {
            throw IllegalStateException("Temporary file ${temp.name} does not exist.")
        }
        if (!target.exists()) {
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            return
        }

        val backup = backupFileFor(target)
        if (backup.exists()) backup.delete()

        val renamedOldToBackup = target.renameTo(backup)
        if (renamedOldToBackup) {
            try {
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                backup.delete()
            } catch (e: Exception) {
                if (target.exists()) target.delete()
                backup.renameTo(target)
                throw e
            }
        } else {
            target.copyTo(backup, overwrite = true)
            try {
                temp.copyTo(target, overwrite = true)
                temp.delete()
                backup.delete()
            } catch (e: Exception) {
                try {
                    backup.copyTo(target, overwrite = true)
                } catch (_: Exception) {
                }
                backup.delete()
                throw e
            }
        }
    }

    fun moveFileSafely(source: File, dest: File): Boolean {
        if (!source.exists() || !source.isFile) return false
        dest.parentFile?.let { if (!it.exists()) it.mkdirs() }
        if (!dest.exists() && source.renameTo(dest)) {
            return true
        }
        val expectedSize = source.length()
        val staging = File(dest.parentFile, ".${dest.name}.move.tmp")
        return try {
            FileInputStream(source).use { input ->
                FileOutputStream(staging).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                    }
                    output.fd.sync()
                }
            }
            if (staging.length() != expectedSize) {
                staging.delete()
                return false
            }
            replaceTargetWithTemp(staging, dest)
            if (!source.delete()) {
                // Keep dest intact rather than dropping both copies, fail cleanly if source cannot be removed?
                // Wait: if source still exists after copy+replace, both exist; caller can handle or retry delete.
                return false
            }
            true
        } catch (_: Exception) {
            staging.delete()
            false
        }
    }

    fun notifyMediaScanner(context: Context, paths: Collection<String>) {
        val valid = paths.filter { it.isNotBlank() }.distinct()
        if (valid.isEmpty()) return
        try {
            MediaScannerConnection.scanFile(
                context.applicationContext,
                valid.toTypedArray(),
                null,
                null
            )
        } catch (_: Throwable) {
            // Safe no-op in headless/test environments
        }
    }

    private fun backupFileFor(target: File): File =
        File(target.parentFile, "${target.name}.bak")
}

data class ExtractedMediaMetadata(
    val durationMs: Long = 0L,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val mimeType: String? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0
)

data class StoredFileResult(
    val sizeBytes: Long,
    val metadata: ExtractedMediaMetadata,
    val contentHash: String
)

class MediaStorage(private val context: Context) {

    val mediaDir: File
        get() = File(context.filesDir, "media").apply { if (!exists()) mkdirs() }

    val libraryDir: File
        get() = File(context.filesDir, "library").apply { if (!exists()) mkdirs() }

    val recycleDir: File
        get() = File(context.filesDir, "recycle_bin").apply { if (!exists()) mkdirs() }

    fun safeChildFile(baseDir: File, fileName: String): File {
        if (!baseDir.exists()) baseDir.mkdirs()
        val leaf = fileName
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace("..", "")
            .trim()
            .ifEmpty { "file_${System.currentTimeMillis()}" }
        val target = File(baseDir, leaf)
        val canonicalBase = baseDir.canonicalPath
        val canonicalTarget = target.canonicalPath
        require(canonicalTarget.startsWith("$canonicalBase${File.separator}")) {
            "Resolved path escapes base directory."
        }
        return target
    }

    fun fileFor(storedName: String): File {
        require(isSafeFileName(storedName)) { "Invalid media file name." }
        val target = File(mediaDir, storedName)
        val canonicalBase = mediaDir.canonicalPath
        val canonicalTarget = target.canonicalPath
        require(canonicalTarget.startsWith("$canonicalBase${File.separator}")) {
            "Resolved media path escapes private media directory."
        }
        return target
    }

    fun libraryFileFor(storedName: String): File {
        require(isSafeFileName(storedName)) { "Invalid library file name." }
        val target = File(libraryDir, storedName)
        val canonicalBase = libraryDir.canonicalPath
        val canonicalTarget = target.canonicalPath
        require(canonicalTarget.startsWith("$canonicalBase${File.separator}")) {
            "Resolved library path escapes private library directory."
        }
        return target
    }

    fun recycleFileFor(recycledName: String): File {
        require(isSafeFileName(recycledName)) { "Invalid recycle bin file name." }
        val target = File(recycleDir, recycledName)
        val canonicalBase = recycleDir.canonicalPath
        val canonicalTarget = target.canonicalPath
        require(canonicalTarget.startsWith("$canonicalBase${File.separator}")) {
            "Resolved recycle bin path escapes recycle directory."
        }
        return target
    }

    fun resolveAccessibleDeviceFile(path: String?): File? {
        if (path.isNullOrBlank()) return null
        return try {
            val file = File(path)
            val canonical = file.canonicalPath
            if (isSystemRestrictedPath(canonical)) return null
            if (file.exists() && file.isFile && file.canRead()) file else null
        } catch (_: Exception) {
            null
        }
    }

    fun isSystemRestrictedPath(canonicalPath: String): Boolean {
        val norm = canonicalPath.replace('\\', '/')
        val ownPkg = context.packageName
        val systemRoots = listOf("/data/", "/system/", "/proc/", "/sys/", "/dev/", "/vendor/", "/apex/", "/mnt/asec/", "/mnt/obb/")
        if (systemRoots.any { norm.startsWith(it) || norm == it.removeSuffix("/") }) {
            // Allow this app's own private filesDir/cacheDir in case a test injects temp/app dirs
            val appDataPath = context.filesDir.parentFile?.canonicalPath?.replace('\\', '/')
            if (appDataPath == null || (!norm.startsWith("$appDataPath/") && norm != appDataPath)) {
                return true
            }
        }
        if (norm.contains("/.android_secure") || norm.endsWith("/.android_secure")) return true
        val lower = norm.lowercase()
        val androidDataIdx = lower.indexOf("/android/data")
        if (androidDataIdx >= 0) {
            val suffix = norm.substring(androidDataIdx + "/android/data".length)
            if (suffix.isEmpty() || suffix == "/") return true
            if (!suffix.startsWith("/$ownPkg") || (suffix.length > ownPkg.length + 1 && suffix[ownPkg.length + 1] != '/')) {
                return true
            }
        }
        val androidObbIdx = lower.indexOf("/android/obb")
        if (androidObbIdx >= 0) {
            val suffix = norm.substring(androidObbIdx + "/android/obb".length)
            if (suffix.isEmpty() || suffix == "/") return true
            if (!suffix.startsWith("/$ownPkg") || (suffix.length > ownPkg.length + 1 && suffix[ownPkg.length + 1] != '/')) {
                return true
            }
        }
        return false
    }

    fun resolveLocalFile(entry: FileEntry): File? {
        if (entry.isDeviceFile) return resolveAccessibleDeviceFile(entry.deviceFilePath)
        if (entry.isLinkedExternal || !isSafeFileName(entry.storedName)) return null
        val inLib = libraryFileFor(entry.storedName)
        if (inLib.exists() && inLib.isFile) return inLib
        val inMedia = fileFor(entry.storedName)
        if (inMedia.exists() && inMedia.isFile) return inMedia
        return null
    }

    fun resolveFileUri(entry: FileEntry): Uri? {
        if (entry.isDeviceFile) {
            return resolveAccessibleDeviceFile(entry.deviceFilePath)?.let { Uri.fromFile(it) }
        }
        if (entry.isLinkedExternal) {
            val uri = Uri.parse(entry.externalUri)
            return if (isUriReadable(uri)) uri else null
        }
        return resolveLocalFile(entry)?.let { Uri.fromFile(it) }
    }

    fun shareableContentUri(entry: FileEntry): Uri? {
        if (entry.isLinkedExternal) {
            val uri = Uri.parse(entry.externalUri)
            return if (isUriReadable(uri)) uri else null
        }
        val local = resolveLocalFile(entry) ?: return null
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", local)
        } catch (_: Exception) {
            try {
                val shareDir = File(context.cacheDir, "shared").apply { if (!exists()) mkdirs() }
                val cachedCopy = safeChildFile(shareDir, entry.name)
                local.copyTo(cachedCopy, overwrite = true)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cachedCopy)
            } catch (_: Exception) {
                null
            }
        }
    }

    fun hasMediaFile(storedName: String): Boolean {
        if (!isSafeFileName(storedName)) return false
        val inLib = libraryFileFor(storedName)
        if (inLib.exists() && inLib.isFile) return true
        val inMedia = fileFor(storedName)
        return inMedia.exists() && inMedia.isFile
    }

    fun hasEntryFile(storedName: String): Boolean = hasMediaFile(storedName)

    fun uriForItem(item: MediaItem): Uri? {
        if (item.isDeviceFile) {
            return resolveAccessibleDeviceFile(item.deviceFilePath)?.let { Uri.fromFile(it) }
        }
        if (item.isLinkedExternal) {
            val uri = Uri.parse(item.externalUri)
            return if (isUriReadable(uri)) uri else null
        }
        if (!isSafeFileName(item.storedName)) return null
        val inLib = libraryFileFor(item.storedName)
        if (inLib.exists() && inLib.isFile) return Uri.fromFile(inLib)
        val inMedia = fileFor(item.storedName)
        return if (inMedia.exists() && inMedia.isFile) Uri.fromFile(inMedia) else null
    }

    fun isUriReadable(uri: Uri): Boolean {
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var displayName: String? = null
        var size = -1L
        if (uri.scheme == "file") {
            uri.path?.let { p ->
                val f = File(p)
                if (f.exists()) {
                    displayName = f.name
                    size = f.length()
                }
            }
        }
        if (displayName == null) {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
            } catch (_: Exception) {
                // Fall back to URI last path segment
            }
        }
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "media_file"
        return resolvedName to size.coerceAtLeast(0L)
    }

    fun queryLastModified(uri: Uri): Long {
        if (uri.scheme == "file") {
            val p = uri.path
            if (!p.isNullOrBlank()) {
                val mod = File(p).lastModified()
                if (mod > 0L) return mod
            }
        }
        return System.currentTimeMillis()
    }

    fun computeSha256ForFile(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { stream ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    fun computeSha256ForUri(uri: Uri): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val stream = context.contentResolver.openInputStream(uri) ?: return null
            stream.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    fun extractMetadata(uri: Uri): ExtractedMediaMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()?.takeIf { it.isNotEmpty() }
            val artist = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))
                ?.trim()?.takeIf { it.isNotEmpty() }
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()?.takeIf { it.isNotEmpty() }
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?.trim()?.takeIf { it.isNotEmpty() }
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            ExtractedMediaMetadata(
                durationMs = duration,
                title = title,
                artist = artist,
                album = album,
                mimeType = mime,
                videoWidth = width,
                videoHeight = height
            )
        } catch (_: Exception) {
            ExtractedMediaMetadata()
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    suspend fun saveFromUri(uri: Uri, storedName: String): StoredFileResult =
        saveEntryFromUri(uri, storedName, extractMediaMeta = true, targetDir = mediaDir)

    suspend fun saveEntryFromUri(
        uri: Uri,
        storedName: String,
        extractMediaMeta: Boolean = true,
        targetDir: File = libraryDir
    ): StoredFileResult {
        require(isSafeFileName(storedName)) { "Invalid file name." }
        if (!targetDir.exists()) targetDir.mkdirs()
        val target = File(targetDir, storedName)
        val tempFile = File(targetDir, "$storedName.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Cannot open selected file.")
            input.use { stream ->
                FileOutputStream(tempFile).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        totalBytes += read
                    }
                    out.fd.sync()
                }
            }
            if (totalBytes <= 0L) {
                tempFile.delete()
                throw IllegalStateException("Selected file is empty.")
            }
            AtomicFileOps.replaceTargetWithTemp(tempFile, target)
            val metadata = if (extractMediaMeta) {
                extractMetadata(Uri.fromFile(target))
            } else {
                ExtractedMediaMetadata()
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            return StoredFileResult(
                sizeBytes = totalBytes,
                metadata = metadata,
                contentHash = hash
            )
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    fun saveBytesToLibrary(bytes: ByteArray, storedName: String): StoredFileResult {
        val target = libraryFileFor(storedName)
        val tempFile = File(libraryDir, "$storedName.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        return try {
            FileOutputStream(tempFile).use { out ->
                out.write(bytes)
                digest.update(bytes)
                out.fd.sync()
            }
            AtomicFileOps.replaceTargetWithTemp(tempFile, target)
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            StoredFileResult(
                sizeBytes = bytes.size.toLong(),
                metadata = ExtractedMediaMetadata(),
                contentHash = hash
            )
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    fun copyMediaFile(sourceStoredName: String, targetStoredName: String): Long {
        return copyEntryFile(sourceStoredName, targetStoredName)
    }

    fun copyEntryFile(sourceStoredName: String, targetStoredName: String): Long {
        require(isSafeFileName(sourceStoredName) && isSafeFileName(targetStoredName)) {
            "Invalid file name."
        }
        val inLib = File(libraryDir, sourceStoredName)
        val inMedia = File(mediaDir, sourceStoredName)
        val source = when {
            inLib.exists() && inLib.isFile -> inLib
            inMedia.exists() && inMedia.isFile -> inMedia
            else -> throw IllegalStateException("Original file could not be read from local storage.")
        }
        val target = if (inLib.exists()) libraryFileFor(targetStoredName) else fileFor(targetStoredName)
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        return target.length()
    }

    fun moveFileToRecycleBin(storedName: String, recycledName: String): Boolean {
        if (!isSafeFileName(storedName) || !isSafeFileName(recycledName)) return false
        val inLib = File(libraryDir, storedName)
        val inMedia = File(mediaDir, storedName)
        val source = when {
            inLib.exists() && inLib.isFile -> inLib
            inMedia.exists() && inMedia.isFile -> inMedia
            else -> return false
        }
        val dest = recycleFileFor(recycledName)
        return AtomicFileOps.moveFileSafely(source, dest)
    }

    fun restoreFileFromRecycleBin(recycledName: String, targetStoredName: String): Boolean {
        if (!isSafeFileName(recycledName) || !isSafeFileName(targetStoredName)) return false
        val src = recycleFileFor(recycledName)
        if (!src.exists() || !src.isFile) return false
        val dest = libraryFileFor(targetStoredName)
        return AtomicFileOps.moveFileSafely(src, dest)
    }

    fun deleteRecycleFile(recycledName: String): Boolean {
        if (!isSafeFileName(recycledName)) return false
        val file = recycleFileFor(recycledName)
        return !file.exists() || file.delete()
    }

    fun deleteMediaFile(storedName: String) {
        deleteEntryFile(storedName)
    }

    fun deleteEntryFile(storedName: String) {
        if (!isSafeFileName(storedName)) return
        libraryFileFor(storedName).delete()
        fileFor(storedName).delete()
    }

    fun cleanupTempFiles(): Long {
        var reclaimed = 0L
        listOf(mediaDir, libraryDir, recycleDir, context.filesDir).forEach { dir ->
            dir.listFiles()?.forEach { file ->
                if (file.isFile && (file.name.endsWith(".tmp") || file.name.endsWith(".bak"))) {
                    reclaimed += file.length()
                    file.delete()
                }
            }
        }
        val shareDir = File(context.cacheDir, "shared")
        if (shareDir.exists()) {
            shareDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    reclaimed += file.length()
                    file.delete()
                }
            }
        }
        return reclaimed
    }

    fun tempFilesSizeBytes(): Long {
        val baseTemp = listOf(mediaDir, libraryDir, recycleDir, context.filesDir).sumOf { dir ->
            dir.listFiles()
                ?.filter { it.isFile && (it.name.endsWith(".tmp") || it.name.endsWith(".bak")) }
                ?.sumOf { it.length() } ?: 0L
        }
        val shareBytes = File(context.cacheDir, "shared").let { dir ->
            if (dir.exists()) dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L else 0L
        }
        return baseTemp + shareBytes
    }

    fun totalPrivateBytes(): Long {
        return listOf(mediaDir, libraryDir).sumOf { dir ->
            if (!dir.exists()) 0L
            else dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.sumOf { it.length() } ?: 0L
        }
    }

    private fun isSafeFileName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        return true
    }
}
