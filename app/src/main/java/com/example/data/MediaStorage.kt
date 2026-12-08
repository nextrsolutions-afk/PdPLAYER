package com.example.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.MediaItem
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

data class StoredFileResult(
    val sizeBytes: Long,
    val durationMs: Long,
    val contentHash: String
)

class MediaStorage(private val context: Context) {

    private val mediaDir: File
        get() = File(context.filesDir, "media").apply { if (!exists()) mkdirs() }

    fun fileFor(storedName: String): File = File(mediaDir, storedName)

    fun hasMediaFile(storedName: String): Boolean {
        if (storedName.isBlank()) return false
        val f = fileFor(storedName)
        return f.exists() && f.isFile && f.length() > 0L
    }

    fun uriForItem(item: MediaItem): Uri? {
        if (item.isLinkedExternal) {
            val uri = Uri.parse(item.externalUri)
            return if (isUriReadable(uri)) uri else null
        }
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

    fun extractDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    fun saveFromUri(uri: Uri, storedName: String): StoredFileResult {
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
            val durationMs = extractDurationMs(Uri.fromFile(target))
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            return StoredFileResult(
                sizeBytes = totalBytes,
                durationMs = durationMs,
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
        if (storedName.isBlank()) return
        fileFor(storedName).delete()
    }

    fun totalPrivateBytes(): Long {
        val dir = mediaDir
        if (!dir.exists()) return 0L
        return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }
}
