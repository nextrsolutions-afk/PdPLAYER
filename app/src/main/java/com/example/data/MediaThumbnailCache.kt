package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.example.model.MediaItem
import com.example.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MediaThumbnailCache(private val context: Context) {

    private val thumbDir: File
        get() = File(context.cacheDir, "thumbnails").apply { if (!exists()) mkdirs() }

    private val memoryCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(MAX_MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun getCachedBitmap(itemId: String): Bitmap? = memoryCache.get(itemId)

    fun artworkUriIfCached(itemId: String): Uri? {
        val file = thumbFile(itemId)
        return if (file.exists() && file.length() > 0L) Uri.fromFile(file) else null
    }

    suspend fun getOrLoadThumbnail(item: MediaItem, uri: Uri?): Bitmap? = withContext(Dispatchers.IO) {
        memoryCache.get(item.id)?.let { return@withContext it }

        val diskFile = thumbFile(item.id)
        if (diskFile.exists() && diskFile.length() > 0L) {
            val decoded = BitmapFactory.decodeFile(diskFile.absolutePath)
            if (decoded != null) {
                memoryCache.put(item.id, decoded)
                return@withContext decoded
            } else {
                diskFile.delete()
            }
        }

        val resolvedUri = uri ?: return@withContext null
        val extracted = extractThumbnailBitmap(item.kind, resolvedUri) ?: return@withContext null
        val scaled = downscaleBitmap(extracted, MAX_THUMB_DIMENSION)
        if (scaled !== extracted) {
            extracted.recycle()
        }

        val tempThumb = File(thumbDir, "${diskFile.name}.tmp")
        try {
            FileOutputStream(tempThumb).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            AtomicFileOps.replaceTargetWithTemp(tempThumb, diskFile)
            trimDiskCacheIfNeeded()
        } catch (_: Exception) {
            tempThumb.delete()
        }

        memoryCache.put(item.id, scaled)
        scaled
    }

    private fun trimDiskCacheIfNeeded() {
        val dir = thumbDir
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_BYTES) return
        val oldestFirst = files.sortedBy { it.lastModified() }
        for (f in oldestFirst) {
            if (total <= TARGET_DISK_AFTER_TRIM_BYTES) break
            val len = f.length()
            if (f.delete()) {
                total -= len
            }
        }
    }

    fun invalidate(itemId: String) {
        memoryCache.remove(itemId)
        thumbFile(itemId).delete()
    }

    fun cacheSizeBytes(): Long {
        val dir = thumbDir
        if (!dir.exists()) return 0L
        return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }

    fun clearAll(): Long {
        memoryCache.evictAll()
        val dir = thumbDir
        if (!dir.exists()) return 0L
        var removed = 0L
        dir.listFiles()?.forEach { file ->
            if (file.isFile) {
                removed += file.length()
                file.delete()
            }
        }
        return removed
    }

    private fun thumbFile(itemId: String): File {
        val safeId = itemId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(thumbDir, "$safeId.jpg")
    }

    private fun extractThumbnailBitmap(kind: MediaKind, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            if (kind == MediaKind.AUDIO) {
                val picture = retriever.embeddedPicture ?: return null
                decodeSampledBytes(picture, MAX_THUMB_DIMENSION)
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        1_000_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        MAX_THUMB_DIMENSION,
                        MAX_THUMB_DIMENSION
                    ) ?: retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        MAX_THUMB_DIMENSION,
                        MAX_THUMB_DIMENSION
                    )
                } else {
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun decodeSampledBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun downscaleBitmap(bitmap: Bitmap, maxDim: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= maxDim && height <= maxDim) return bitmap
        val ratio = width.toFloat() / height.toFloat().coerceAtLeast(1f)
        val targetWidth: Int
        val targetHeight: Int
        if (width >= height) {
            targetWidth = maxDim
            targetHeight = (maxDim / ratio).toInt().coerceAtLeast(1)
        } else {
            targetHeight = maxDim
            targetWidth = (maxDim * ratio).toInt().coerceAtLeast(1)
        }
        return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    }

    companion object {
        private const val MAX_MEMORY_BYTES = 16 * 1024 * 1024
        private const val MAX_DISK_BYTES = 64L * 1024L * 1024L
        private const val TARGET_DISK_AFTER_TRIM_BYTES = 48L * 1024L * 1024L
        private const val MAX_THUMB_DIMENSION = 320
    }
}
