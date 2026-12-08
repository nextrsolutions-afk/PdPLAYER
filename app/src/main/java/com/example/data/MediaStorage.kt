package com.example.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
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

    private val mediaDir: File
        get() = File(context.filesDir, "media").apply { if (!exists()) mkdirs() }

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

    fun deleteMediaFile(storedName: String) {
        if (!isSafeFileName(storedName)) return
        fileFor(storedName).delete()
    }

    fun cleanupTempFiles(): Long {
        var reclaimed = 0L
        mediaDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".tmp")) {
                reclaimed += file.length()
                file.delete()
            }
        }
        context.filesDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".tmp")) {
                reclaimed += file.length()
                file.delete()
            }
        }
        return reclaimed
    }

    fun tempFilesSizeBytes(): Long {
        val mediaTmp = mediaDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".tmp") }
            ?.sumOf { it.length() } ?: 0L
        val rootTmp = context.filesDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".tmp") }
            ?.sumOf { it.length() } ?: 0L
        return mediaTmp + rootTmp
    }

    fun totalPrivateBytes(): Long {
        val dir = mediaDir
        if (!dir.exists()) return 0L
        return dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.sumOf { it.length() } ?: 0L
    }

    private fun isSafeFileName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        return true
    }
}
