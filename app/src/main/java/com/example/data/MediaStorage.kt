package com.example.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.model.FileEntry
import com.example.model.MediaItem
import com.example.model.RecycleBinEntry
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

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
        require(isSafeFileName(storedName)) { "Invalid file name." }
        val target = File(libraryDir, storedName)
        val canonicalBase = libraryDir.canonicalPath
        val canonicalTarget = target.canonicalPath
        require(canonicalTarget.startsWith("$canonicalBase${File.separator}")) {
            "Resolved file path escapes private library directory."
        }
        return target
    }

    fun recycleFileFor(recycledFileName: String): File {
        require(isSafeFileName(recycledFileName)) { "Invalid recycled file name." }
        val target = File(recycleDir, recycledFileName)
        val canonicalBase = recycleDir.canonicalPath
        val canonicalTarget = target.canonicalPath
        require(canonicalTarget.startsWith("$canonicalBase${File.separator}")) {
            "Resolved recycle path escapes recycle bin directory."
        }
        return target
    }

    fun safeChildFile(baseDir: File, relativePath: String): File {
        if (!baseDir.exists()) baseDir.mkdirs()
        val cleanLeaf = relativePath
            .replace('\\', '/')
            .substringAfterLast('/')
            .trim()
            .let { if (it.isEmpty() || it == "." || it == "..") "file_${UUID.randomUUID().toString().take(6)}" else it }
        val target = File(baseDir, cleanLeaf)
        val canonicalBase = baseDir.canonicalPath
        val canonicalTarget = target.canonicalPath
        require(canonicalTarget.startsWith("$canonicalBase${File.separator}")) {
            "Resolved child path escapes base directory."
        }
        return target
    }

    fun resolveLocalFile(entry: FileEntry): File? {
        if (entry.isLinkedExternal) return null
        val devPath = entry.externalPath
        if (!devPath.isNullOrBlank()) {
            val f = File(devPath)
            val appPriv = listOfNotNull(
                runCatching { context.filesDir.canonicalPath }.getOrNull(),
                runCatching { context.cacheDir.canonicalPath }.getOrNull()
            )
            val canon = runCatching { f.canonicalPath }.getOrNull() ?: return null
            if (DeviceStorageScanner.isProtectedPath(canon, appPriv)) return null
            return if (f.exists() && f.isFile && f.canRead()) f else null
        }
        if (entry.storedName.isBlank() || !isSafeFileName(entry.storedName)) return null
        val libFile = libraryFileFor(entry.storedName)
        if (libFile.exists() && libFile.isFile) return libFile
        val medFile = fileFor(entry.storedName)
        if (medFile.exists() && medFile.isFile) return medFile
        return null
    }

    fun hasEntryFile(entry: FileEntry): Boolean {
        return resolveLocalFile(entry) != null
    }

    fun uriForEntry(entry: FileEntry): Uri? {
        if (entry.isLinkedExternal) {
            return entry.externalUri?.let { Uri.parse(it) }
        }
        return resolveLocalFile(entry)?.let { Uri.fromFile(it) }
    }

    fun shareableContentUri(entry: FileEntry): Uri? {
        if (entry.isLinkedExternal) {
            return entry.externalUri?.let { Uri.parse(it) }
        }
        val file = resolveLocalFile(entry) ?: return null
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (_: Exception) {
            null
        }
    }

    fun computeSha256ForFile(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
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

    fun computeSha256ForUri(uri: Uri): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            } ?: return null
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    fun hasMediaFile(storedName: String): Boolean {
        if (!isSafeFileName(storedName)) return false
        val f = fileFor(storedName)
        return f.exists() && f.isFile && f.length() > 0L
    }

    fun uriForItem(item: MediaItem): Uri? {
        if (item.isLinkedExternal) {
            val uri = Uri.parse(item.externalUri)
            return if (isUriReadable(uri)) uri else null
        }
        val devPath = item.externalPath
        if (!devPath.isNullOrBlank()) {
            val f = File(devPath)
            return if (f.exists() && f.isFile && f.canRead()) Uri.fromFile(f) else null
        }
        if (!isSafeFileName(item.storedName)) return null
        val file = fileFor(item.storedName)
        return if (file.exists() && file.isFile) Uri.fromFile(file) else null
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
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "media_file"
        return resolvedName to size.coerceAtLeast(0L)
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

    suspend fun saveFromUri(uri: Uri, storedName: String): StoredFileResult {
        val target = fileFor(storedName)
        val tempFile = File(mediaDir, "$storedName.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Cannot open selected media file.")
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
            if (target.exists()) target.delete()
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
            val metadata = extractMetadata(Uri.fromFile(target))
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            return StoredFileResult(
                sizeBytes = totalBytes,
                metadata = metadata,
                contentHash = hash
            )
        } catch (e: Exception) {
            tempFile.delete()
            target.delete()
            throw e
        }
    }

    fun copyMediaFile(sourceStoredName: String, targetStoredName: String): Long {
        val source = fileFor(sourceStoredName)
        if (!source.exists()) {
            throw IllegalStateException("Original media file could not be read from local storage.")
        }
        val target = fileFor(targetStoredName)
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        return target.length()
    }

    fun writeLibraryTextFile(storedName: String, content: String): StoredFileResult {
        val target = libraryFileFor(storedName)
        val tempFile = File(libraryDir, "$storedName.tmp")
        val bytes = content.toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(bytes)
        try {
            FileOutputStream(tempFile).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (target.exists()) target.delete()
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            return StoredFileResult(
                sizeBytes = bytes.size.toLong(),
                metadata = ExtractedMediaMetadata(mimeType = "text/plain"),
                contentHash = hash
            )
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    suspend fun saveLibraryFileFromUri(uri: Uri, storedName: String): StoredFileResult {
        val target = libraryFileFor(storedName)
        val tempFile = File(libraryDir, "$storedName.tmp")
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
            if (target.exists()) target.delete()
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            return StoredFileResult(
                sizeBytes = totalBytes,
                metadata = ExtractedMediaMetadata(),
                contentHash = hash
            )
        } catch (e: Exception) {
            tempFile.delete()
            target.delete()
            throw e
        }
    }

    fun copyEntryFile(source: FileEntry, targetStoredName: String): Long {
        val srcFile = resolveLocalFile(source)
            ?: throw IllegalStateException("Original file could not be read from local storage.")
        val target = if (source.mediaKindOrNull != null) {
            fileFor(targetStoredName)
        } else {
            libraryFileFor(targetStoredName)
        }
        FileInputStream(srcFile).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        return target.length()
    }

    fun moveEntryToRecycleBin(entry: FileEntry, recycledFileName: String): Boolean {
        val srcFile = resolveLocalFile(entry) ?: return false
        val destFile = recycleFileFor(recycledFileName)
        if (destFile.exists()) destFile.delete()
        if (!srcFile.renameTo(destFile)) {
            srcFile.copyTo(destFile, overwrite = true)
            srcFile.delete()
        }
        return destFile.exists()
    }

    fun restoreEntryFromRecycleBin(recycleEntry: RecycleBinEntry, targetStoredName: String): Long {
        val src = recycleFileFor(recycleEntry.recycledFileName)
        if (!src.exists()) {
            throw IllegalStateException("Recycled file is missing from storage.")
        }
        val dest = if (recycleEntry.entry.mediaKindOrNull != null) {
            fileFor(targetStoredName)
        } else {
            libraryFileFor(targetStoredName)
        }
        if (dest.exists()) dest.delete()
        if (!src.renameTo(dest)) {
            src.copyTo(dest, overwrite = true)
            src.delete()
        }
        return dest.length()
    }

    fun deleteRecycledFile(recycledFileName: String) {
        if (!isSafeFileName(recycledFileName)) return
        recycleFileFor(recycledFileName).delete()
    }

    fun deleteMediaFile(storedName: String) {
        if (!isSafeFileName(storedName)) return
        fileFor(storedName).delete()
        libraryFileFor(storedName).delete()
    }

    fun cleanupTempFiles(): Long {
        var reclaimed = 0L
        listOf(mediaDir, libraryDir, recycleDir, context.filesDir).forEach { dir ->
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".tmp")) {
                    reclaimed += file.length()
                    file.delete()
                }
            }
        }
        return reclaimed
    }

    fun tempFilesSizeBytes(): Long {
        return listOf(mediaDir, libraryDir, recycleDir, context.filesDir).sumOf { dir ->
            dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".tmp") }
                ?.sumOf { it.length() } ?: 0L
        }
    }

    fun totalPrivateBytes(): Long {
        val mediaTotal = mediaDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") }
            ?.sumOf { it.length() } ?: 0L
        val libraryTotal = libraryDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") }
            ?.sumOf { it.length() } ?: 0L
        return mediaTotal + libraryTotal
    }

    fun validateWritableDeviceDir(dir: File) {
        val appPriv = listOfNotNull(
            runCatching { context.filesDir.canonicalPath }.getOrNull(),
            runCatching { context.cacheDir.canonicalPath }.getOrNull()
        )
        val canon = runCatching { dir.canonicalPath }.getOrNull()
            ?: throw SecurityException("Directory path is invalid.")
        if (DeviceStorageScanner.isProtectedPath(canon, appPriv)) {
            throw SecurityException("This directory is protected by Android and cannot be modified.")
        }
        if (!dir.exists() || !dir.isDirectory || !dir.canWrite()) {
            throw IllegalStateException("Destination folder is not writable.")
        }
    }

    fun createDeviceDirectory(parentDir: File, folderName: String): File {
        validateWritableDeviceDir(parentDir)
        val trimmed = folderName.trim()
        if (!isSafeFileName(trimmed)) {
            throw IllegalArgumentException("Enter a valid folder name.")
        }
        val target = File(parentDir, trimmed)
        val canonParent = parentDir.canonicalPath
        val canonTarget = target.canonicalPath
        if (!canonTarget.startsWith("$canonParent${File.separator}")) {
            throw SecurityException("Invalid folder destination.")
        }
        if (target.exists()) {
            throw IllegalArgumentException("A file or folder named $trimmed already exists.")
        }
        if (!target.mkdir()) {
            throw IllegalStateException("Could not create folder $trimmed.")
        }
        return target
    }

    fun createDeviceTextFile(parentDir: File, fileName: String, content: String): File {
        validateWritableDeviceDir(parentDir)
        val trimmed = fileName.trim()
        if (!isSafeFileName(trimmed)) {
            throw IllegalArgumentException("Enter a valid file name.")
        }
        val target = File(parentDir, trimmed)
        val canonParent = parentDir.canonicalPath
        val canonTarget = target.canonicalPath
        if (!canonTarget.startsWith("$canonParent${File.separator}")) {
            throw SecurityException("Invalid file destination.")
        }
        if (target.exists()) {
            throw IllegalArgumentException("A file named $trimmed already exists.")
        }
        FileOutputStream(target).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        return target
    }

    fun renameDeviceFile(file: File, newName: String): File {
        val parent = file.parentFile ?: throw IllegalStateException("Parent directory not found.")
        validateWritableDeviceDir(parent)
        val trimmed = newName.trim()
        if (!isSafeFileName(trimmed)) {
            throw IllegalArgumentException("Enter a valid name.")
        }
        val ext = if (file.isFile) file.name.substringAfterLast('.', "") else ""
        val resolvedName = if (ext.isNotEmpty() && !trimmed.lowercase().endsWith(".${ext.lowercase()}")) {
            "$trimmed.$ext"
        } else {
            trimmed
        }
        val dest = File(parent, resolvedName)
        if (dest.canonicalPath == file.canonicalPath) return file
        if (dest.exists()) {
            throw IllegalArgumentException("$resolvedName already exists in this folder.")
        }
        if (!file.renameTo(dest)) {
            throw IllegalStateException("Could not rename ${file.name}.")
        }
        return dest
    }

    fun copyDeviceFile(sourceFile: File, targetDir: File): File {
        validateWritableDeviceDir(targetDir)
        if (!sourceFile.exists() || !sourceFile.isFile || !sourceFile.canRead()) {
            throw IllegalStateException("Source file ${sourceFile.name} could not be read.")
        }
        val target = disambiguateDeviceFile(targetDir, sourceFile.name)
        val temp = File(targetDir, ".${target.name}.${UUID.randomUUID().toString().take(6)}.tmp")
        try {
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(temp).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.fd.sync()
                }
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = false)
                temp.delete()
            }
            return target
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    fun moveDeviceFile(sourceFile: File, targetDir: File): File {
        validateWritableDeviceDir(targetDir)
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw IllegalStateException("Source file ${sourceFile.name} does not exist.")
        }
        if (sourceFile.parentFile?.canonicalPath == targetDir.canonicalPath) {
            return sourceFile
        }
        val target = disambiguateDeviceFile(targetDir, sourceFile.name)
        if (sourceFile.renameTo(target)) {
            return target
        }
        val copied = copyDeviceFile(sourceFile, targetDir)
        if (copied.exists() && copied.length() == sourceFile.length()) {
            sourceFile.delete()
        }
        return copied
    }

    fun deleteDeviceFile(file: File): Boolean {
        val appPriv = listOfNotNull(
            runCatching { context.filesDir.canonicalPath }.getOrNull(),
            runCatching { context.cacheDir.canonicalPath }.getOrNull()
        )
        val canon = runCatching { file.canonicalPath }.getOrNull() ?: return false
        if (DeviceStorageScanner.isProtectedPath(canon, appPriv)) {
            throw SecurityException("Protected path cannot be deleted.")
        }
        return if (file.isDirectory) file.deleteRecursively() else file.delete()
    }

    private fun disambiguateDeviceFile(dir: File, desiredName: String): File {
        val first = File(dir, desiredName)
        if (!first.exists()) return first
        val dot = desiredName.lastIndexOf('.')
        val base = if (dot > 0) desiredName.substring(0, dot) else desiredName
        val ext = if (dot > 0) desiredName.substring(dot) else ""
        var suffix = 2
        while (true) {
            val candidate = File(dir, "$base ($suffix)$ext")
            if (!candidate.exists()) return candidate
            suffix++
        }
    }

    private fun isSafeFileName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        return true
    }
}
