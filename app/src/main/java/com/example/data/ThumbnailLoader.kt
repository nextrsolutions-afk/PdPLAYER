package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.example.model.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ThumbnailLoader(private val context: Context) {

    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun loadThumbnail(
        key: String,
        uri: Uri,
        category: FileCategory,
        mimeType: String,
        targetSizePx: Int = 160
    ): Bitmap? {
        cache.get(key)?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            try {
                when {
                    category == FileCategory.IMAGE && !mimeType.contains("svg") ->
                        decodeSampledBitmap(uri, targetSizePx)
                    category == FileCategory.VIDEO ->
                        extractVideoFrame(uri, targetSizePx)
                    mimeType == "application/pdf" ->
                        renderPdfFirstPage(uri, targetSizePx)
                    else -> null
                }
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: Exception) {
                null
            }
        }
        if (loaded != null) {
            cache.put(key, loaded)
        }
        return loaded
    }

    fun evict(key: String) {
        cache.remove(key)
    }

    fun clearMemory() {
        cache.evictAll()
    }

    private fun decodeSampledBitmap(uri: Uri, targetSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while ((bounds.outHeight / inSampleSize) > targetSize * 2 &&
            (bounds.outWidth / inSampleSize) > targetSize * 2
        ) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }

    private fun extractVideoFrame(uri: Uri, targetSize: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    1_000_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetSize,
                    targetSize
                ) ?: retriever.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetSize,
                    targetSize
                )
            } else {
                retriever.getFrameAtTime(1_000_000L) ?: retriever.getFrameAtTime(0L)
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

    private fun renderPdfFirstPage(uri: Uri, targetSize: Int): Bitmap? {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        return pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                if (renderer.pageCount <= 0) return null
                renderer.openPage(0).use { page ->
                    val ratio = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.4f
                    val width = targetSize.coerceAtLeast(64)
                    val height = (width * ratio).toInt().coerceIn(64, targetSize * 2)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }
    }
}
