package com.example.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.MediaItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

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

    fun dirForCategory(category: FileCategory): File {
        return if (category == FileCategory.VIDEO || category == FileCategory.AUDIO) {
            mediaDir
        } else {
            libraryDir
        }
    }

    fun fileFor(storedName: String): File {
        require(isSafeFileName(storedName)) { "Invalid media file name." }
        val libTarget = File(libraryDir, storedName)
        if (libTarget.exists() && libTarget.isFile) {
            verifyContained(libraryDir, libTarget)
            return libTarget
        }
        val mediaTarget = File(mediaDir, storedName)
        verifyContained(mediaDir, mediaTarget)
        return mediaTarget
    }

    fun libraryFileFor(storedName: String): File {
        require(isSafeFileName(storedName)) { "Invalid library file name." }
        val target = File(libraryDir, storedName)
        verifyContained(libraryDir, target)
        return target
    }

    fun recycleFileFor(recycledFileName: String): File {
        require(isSafeFileName(recycledFileName)) { "Invalid recycle bin file name." }
        val target = File(recycleDir, recycledFileName)
        verifyContained(recycleDir, target)
        return target
    }

    fun safeChildFile(baseDir: File, relativeName: String): File {
        if (!baseDir.exists()) baseDir.mkdirs()
        val leaf = relativeName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace("..", "_")
            .ifBlank { "file_${System.currentTimeMillis()}" }
        val target = File(baseDir, leaf)
        verifyContained(baseDir, target)
        return target
    }

    private fun verifyContained(baseDir: File, target: File) {
        val canonicalBase = baseDir.canonicalPath
        val canonicalTarget = target.canonicalPath
        require(canonicalTarget.startsWith("$canonicalBase${File.separator}")) {
            "Resolved path escapes app-private directory."
        }
    }

    fun hasMediaFile(storedName: String): Boolean {
        if (!isSafeFileName(storedName)) return false
        val inMedia = File(mediaDir, storedName)
        if (inMedia.exists() && inMedia.isFile && inMedia.length() > 0L) return true
        val inLib = File(libraryDir, storedName)
        return inLib.exists() && inLib.isFile && inLib.length() > 0L
    }

    fun resolveLocalFile(entry: FileEntry): File? {
        if (entry.isLinkedExternal || !isSafeFileName(entry.storedName)) return null
        val preferred = File(dirForCategory(entry.category), entry.storedName)
        if (preferred.exists() && preferred.isFile) return preferred
        val altMedia = File(mediaDir, entry.storedName)
        if (altMedia.exists() && altMedia.isFile) return altMedia
        val altLib = File(libraryDir, entry.storedName)
        if (altLib.exists() && altLib.isFile) return altLib
        return null
    }

    fun uriForItem(item: MediaItem): Uri? {
        if (item.isLinkedExternal) {
            val uri = Uri.parse(item.externalUri)
            return if (isUriReadable(uri)) uri else null
        }
        if (!isSafeFileName(item.storedName)) return null
        val file = fileFor(item.storedName)
        return if (file.exists() && file.isFile) Uri.fromFile(file) else null
    }

    fun uriForEntry(entry: FileEntry): Uri? {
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
        val localFile = resolveLocalFile(entry) ?: return null
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localFile)
        } catch (_: Exception) {
            null
        }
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
        }
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "library_file"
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
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveFromUri(uri: Uri, storedName: String, targetDir: File = mediaDir, extractMediaTags: Boolean = true): StoredFileResult {
        require(isSafeFileName(storedName)) { "Invalid file name." }
        if (!targetDir.exists()) targetDir.mkdirs()
        val target = File(targetDir, storedName)
        verifyContained(targetDir, target)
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
            if (target.exists()) target.delete()
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
            val metadata = if (extractMediaTags) extractMetadata(Uri.fromFile(target)) else ExtractedMediaMetadata()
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

    fun saveBytesToLibrary(bytes: ByteArray, storedName: String): StoredFileResult {
        val target = libraryFileFor(storedName)
        val temp = File(libraryDir, "$storedName.tmp")
        return try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(bytes)
            StoredFileResult(
                sizeBytes = target.length(),
                metadata = ExtractedMediaMetadata(),
                contentHash = digest.digest().joinToString("") { "%02x".format(it) }
            )
        } catch (e: Exception) {
            temp.delete()
            target.delete()
            throw e
        }
    }

    fun copyLocalEntryFile(sourceEntry: FileEntry, targetStoredName: String): Long {
        val source = resolveLocalFile(sourceEntry)
            ?: throw IllegalStateException("Original file could not be read from local storage.")
        val targetDir = dirForCategory(sourceEntry.category)
        if (!targetDir.exists()) targetDir.mkdirs()
        require(isSafeFileName(targetStoredName)) { "Invalid target filename." }
        val target = File(targetDir, targetStoredName)
        verifyContained(targetDir, target)
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        return target.length()
    }

    fun copyMediaFile(sourceStoredName: String, targetStoredName: String): Long {
        val source = fileFor(sourceStoredName)
        if (!source.exists()) {
            throw IllegalStateException("Original media file could not be read from local storage.")
        }
        val targetDir = source.parentFile ?: mediaDir
        val target = File(targetDir, targetStoredName)
        verifyContained(targetDir, target)
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        return target.length()
    }

    fun moveToRecycleBin(entry: FileEntry, recycledFileName: String): Boolean {
        val source = resolveLocalFile(entry) ?: return false
        val dest = recycleFileFor(recycledFileName)
        if (dest.exists()) dest.delete()
        if (source.renameTo(dest)) return true
        return try {
            source.copyTo(dest, overwrite = true)
            source.delete()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun restoreFromRecycleBin(recycledFileName: String, targetEntry: FileEntry): Boolean {
        val recycled = recycleFileFor(recycledFileName)
        if (!recycled.exists()) return false
        val targetDir = dirForCategory(targetEntry.category)
        if (!targetDir.exists()) targetDir.mkdirs()
        require(isSafeFileName(targetEntry.storedName)) { "Invalid restored filename." }
        val dest = File(targetDir, targetEntry.storedName)
        verifyContained(targetDir, dest)
        if (dest.exists()) dest.delete()
        if (recycled.renameTo(dest)) return true
        return try {
            recycled.copyTo(dest, overwrite = true)
            recycled.delete()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun deleteRecycledFile(recycledFileName: String) {
        if (!isSafeFileName(recycledFileName)) return
        recycleFileFor(recycledFileName).delete()
    }

    fun deleteMediaFile(storedName: String) {
        if (!isSafeFileName(storedName)) return
        File(mediaDir, storedName).delete()
        File(libraryDir, storedName).delete()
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
        val mediaBytes = mediaDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.sumOf { it.length() } ?: 0L
        val libBytes = libraryDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.sumOf { it.length() } ?: 0L
        return mediaBytes + libBytes
    }

    private fun isSafeFileName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        return true
    }
}
