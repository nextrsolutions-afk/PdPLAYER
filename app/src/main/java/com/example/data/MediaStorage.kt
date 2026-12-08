package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.FileCategory
import com.example.model.MediaItem
import com.example.model.fileCategoryForName
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

data class ExtractedFileMetadata(
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val bitrate: Int = 0,
    val thumbnailPath: String? = null
)

data class StoredFileResult(
    val sizeBytes: Long,
    val mimeType: String?,
    val contentHash: String,
    val metadata: ExtractedFileMetadata
)

class MediaStorage(private val context: Context) {

    private val mediaDir: File
        get() = File(context.filesDir, "media").apply { if (!exists()) mkdirs() }

    private val thumbDir: File
        get() = File(context.filesDir, "thumbnails").apply { if (!exists()) mkdirs() }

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

    fun queryDisplayNameSizeMime(uri: Uri): Triple<String, Long, String?> {
        var displayName: String? = null
        var size = -1L
        val mimeType = try {
            context.contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }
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
            ?: "file"
        return Triple(resolvedName, size.coerceAtLeast(0L), mimeType)
    }

    fun extractMetadataAndThumbnail(
        uri: Uri,
        fileId: String,
        category: FileCategory
    ): ExtractedFileMetadata {
        return when (category) {
            FileCategory.VIDEOS, FileCategory.AUDIO -> extractMediaMetadata(uri, fileId, category == FileCategory.VIDEOS)
            FileCategory.IMAGES -> extractImageThumbnail(uri, fileId)
            else -> ExtractedFileMetadata()
        }
    }

    private fun extractMediaMetadata(
        uri: Uri,
        fileId: String,
        generateVideoThumb: Boolean
    ): ExtractedFileMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull() ?: 0

            val thumbPath = if (generateVideoThumb) {
                val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
                frame?.let { saveThumbnailBitmap(fileId, it) }
            } else {
                val art = retriever.embeddedPicture
                if (art != null) {
                    BitmapFactory.decodeByteArray(art, 0, art.size)?.let { saveThumbnailBitmap(fileId, it) }
                } else null
            }

            ExtractedFileMetadata(
                durationMs = durationMs,
                width = width,
                height = height,
                bitrate = bitrate,
                thumbnailPath = thumbPath
            )
        } catch (_: Exception) {
            ExtractedFileMetadata()
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun extractImageThumbnail(uri: Uri, fileId: String): ExtractedFileMetadata {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            var sampleSize = 1
            while (maxDim / sampleSize > 320) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            }
            val thumbPath = bitmap?.let { saveThumbnailBitmap(fileId, it) }
            ExtractedFileMetadata(
                width = boundsOpts.outWidth.coerceAtLeast(0),
                height = boundsOpts.outHeight.coerceAtLeast(0),
                thumbnailPath = thumbPath
            )
        } catch (_: Exception) {
            ExtractedFileMetadata()
        }
    }

    private fun saveThumbnailBitmap(fileId: String, bitmap: Bitmap): String? {
        return try {
            val scaled = scaleDownBitmap(bitmap, 256)
            val outFile = File(thumbDir, "$fileId.jpg")
            FileOutputStream(outFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            outFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    private fun scaleDownBitmap(src: Bitmap, maxEdge: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxEdge && h <= maxEdge) return src
        val ratio = if (w >= h) maxEdge.toFloat() / w else maxEdge.toFloat() / h
        return Bitmap.createScaledBitmap(
            src,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    fun saveFromUri(uri: Uri, storedName: String, fileId: String, fileName: String): StoredFileResult {
        val target = fileFor(storedName)
        val tempFile = File(mediaDir, "$storedName.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L
        val mimeType = try {
            context.contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Cannot open selected file.")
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
            val category = fileCategoryForName(fileName)
            val metadata = extractMetadataAndThumbnail(Uri.fromFile(target), fileId, category)
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            return StoredFileResult(
                sizeBytes = totalBytes,
                mimeType = mimeType,
                contentHash = hash,
                metadata = metadata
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
            throw IllegalStateException("Original file could not be read from local storage.")
        }
        val target = fileFor(targetStoredName)
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        return target.length()
    }

    fun deleteMediaFile(storedName: String, thumbnailPath: String? = null) {
        if (storedName.isNotBlank()) {
            fileFor(storedName).delete()
        }
        if (!thumbnailPath.isNullOrBlank()) {
            File(thumbnailPath).delete()
        }
    }

    fun totalPrivateBytes(): Long {
        val dir = mediaDir
        if (!dir.exists()) return 0L
        return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }
}
