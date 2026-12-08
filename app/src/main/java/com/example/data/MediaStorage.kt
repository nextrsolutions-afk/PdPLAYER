package com.example.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.MediaItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

data class StoredFileResult(
    val sizeBytes: Long,
    val durationMs: Long,
    val contentHash: String,
    val createdAt: Long,
    val modifiedAt: Long
)

class MediaStorage(private val context: Context) {

    val mediaDir: File
        get() = File(context.filesDir, "media").apply { if (!exists()) mkdirs() }

    val libraryDir: File
        get() = File(context.filesDir, "library").apply { if (!exists()) mkdirs() }

    val recycleDir: File
        get() = File(context.filesDir, "recycle_bin").apply { if (!exists()) mkdirs() }

    val sharedCacheDir: File
        get() = File(context.cacheDir, "shared").apply { if (!exists()) mkdirs() }

    fun sanitizeStoredName(rawName: String): String {
        val base = rawName.substringAfterLast('/').substringAfterLast('\\')
            .replace("..", "_")
            .trim()
        require(base.isNotEmpty() && base != "." && base != "..") {
            "Invalid storage file name."
        }
        return base
    }

    fun safeChildFile(parent: File, childName: String): File {
        val clean = sanitizeStoredName(childName)
        val candidate = File(parent, clean)
        val parentCanonical = parent.canonicalPath
        val childCanonical = candidate.canonicalPath
        if (childCanonical != parentCanonical && !childCanonical.startsWith(parentCanonical + File.separator)) {
            throw SecurityException("Path traversal blocked for $childName")
        }
        return candidate
    }

    fun fileFor(storedName: String): File {
        if (storedName.isBlank()) return File(libraryDir, "_missing_")
        val clean = sanitizeStoredName(storedName)
        val inLibrary = safeChildFile(libraryDir, clean)
        if (inLibrary.exists()) return inLibrary
        val inMedia = safeChildFile(mediaDir, clean)
        if (inMedia.exists()) return inMedia
        return inLibrary
    }

    fun targetFileForNew(storedName: String): File = safeChildFile(libraryDir, storedName)

    fun recycleFileFor(recycledFileName: String): File = safeChildFile(recycleDir, recycledFileName)

    fun hasMediaFile(storedName: String): Boolean {
        if (storedName.isBlank()) return false
        val f = fileFor(storedName)
        return f.exists() && f.isFile && f.length() >= 0L
    }

    fun uriForItem(item: MediaItem): Uri? {
        if (item.isLinkedExternal) {
            val uri = Uri.parse(item.externalUri)
            return if (isUriReadable(uri)) uri else null
        }
        val file = fileFor(item.storedName)
        return if (file.exists() && file.isFile) Uri.fromFile(file) else null
    }

    fun uriForEntry(entry: FileEntry): Uri? {
        if (entry.isLinkedExternal) {
            val uri = Uri.parse(entry.externalUri)
            return if (isUriReadable(uri)) uri else null
        }
        val file = fileFor(entry.storedName)
        return if (file.exists() && file.isFile) Uri.fromFile(file) else null
    }

    fun shareableContentUri(entry: FileEntry): Uri? {
        if (entry.isLinkedExternal) {
            val uri = Uri.parse(entry.externalUri)
            return if (isUriReadable(uri)) uri else null
        }
        val file = fileFor(entry.storedName)
        if (!file.exists() || !file.isFile) return null
        return contentUriForFile(file)
    }

    fun contentUriForFile(file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            file
        )
    }

    fun isUriReadable(uri: Uri): Boolean {
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun queryDisplayNameSizeAndDates(uri: Uri): Triple<String, Long, Long> {
        var displayName: String? = null
        var size = -1L
        var modified = 0L
        try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    OpenableColumns.DISPLAY_NAME,
                    OpenableColumns.SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (modIdx >= 0 && !cursor.isNull(modIdx)) modified = cursor.getLong(modIdx)
                }
            }
        } catch (_: Exception) {
            // Fall back to URI path / file metadata
        }
        if (uri.scheme == "file" && uri.path != null) {
            val f = File(uri.path!!)
            if (displayName.isNullOrBlank()) displayName = f.name
            if (size < 0L && f.exists()) size = f.length()
            if (modified <= 0L && f.exists()) modified = f.lastModified()
        }
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "file"
        return Triple(resolvedName, size.coerceAtLeast(0L), modified.coerceAtLeast(0L))
    }

    fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        val (name, size, _) = queryDisplayNameSizeAndDates(uri)
        return name to size
    }

    fun extractTimestamps(file: File): Pair<Long, Long> {
        if (!file.exists()) return 0L to 0L
        val modified = file.lastModified().coerceAtLeast(0L)
        val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
                attrs.creationTime().toMillis().takeIf { it > 0L } ?: modified
            } catch (_: Exception) {
                modified
            }
        } else {
            modified
        }
        return created to modified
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

    fun saveFromUri(uri: Uri, storedName: String, category: FileCategory? = null): StoredFileResult {
        val target = targetFileForNew(storedName)
        val tempFile = safeChildFile(libraryDir, "$storedName.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L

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
            if (totalBytes <= 0L && category == null) {
                tempFile.delete()
                throw IllegalStateException("Selected file is empty.")
            }
            if (target.exists()) target.delete()
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
            val durationMs = if (category == null || category == FileCategory.VIDEO || category == FileCategory.AUDIO) {
                extractDurationMs(Uri.fromFile(target))
            } else {
                0L
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val (created, modified) = extractTimestamps(target)
            return StoredFileResult(
                sizeBytes = totalBytes,
                durationMs = durationMs,
                contentHash = hash,
                createdAt = created,
                modifiedAt = modified
            )
        } catch (e: Exception) {
            tempFile.delete()
            target.delete()
            throw e
        }
    }

    fun writeTextFile(storedName: String, content: String): StoredFileResult {
        val target = targetFileForNew(storedName)
        val temp = safeChildFile(libraryDir, "$storedName.tmp")
        val bytes = content.toByteArray(Charsets.UTF_8)
        try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
            val (created, modified) = extractTimestamps(target)
            return StoredFileResult(
                sizeBytes = target.length(),
                durationMs = 0L,
                contentHash = hash,
                createdAt = created,
                modifiedAt = modified
            )
        } catch (e: Exception) {
            temp.delete()
            target.delete()
            throw e
        }
    }

    fun copyMediaFile(sourceStoredName: String, targetStoredName: String): Long {
        val source = fileFor(sourceStoredName)
        if (!source.exists()) {
            throw IllegalStateException("Original file could not be read from local storage.")
        }
        val target = targetFileForNew(targetStoredName)
        val temp = safeChildFile(libraryDir, "$targetStoredName.tmp")
        try {
            FileInputStream(source).use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            return target.length()
        } catch (e: Exception) {
            temp.delete()
            target.delete()
            throw e
        }
    }

    fun moveToRecycleBin(storedName: String, recycledFileName: String): Boolean {
        if (storedName.isBlank()) return false
        val src = fileFor(storedName)
        if (!src.exists()) return false
        val dst = recycleFileFor(recycledFileName)
        if (dst.exists()) dst.delete()
        if (src.renameTo(dst)) return true
        return try {
            src.copyTo(dst, overwrite = true)
            src.delete()
            true
        } catch (_: Exception) {
            dst.delete()
            false
        }
    }

    fun restoreFromRecycleBin(recycledFileName: String, restoredStoredName: String): Boolean {
        val src = recycleFileFor(recycledFileName)
        if (!src.exists()) return false
        val dst = targetFileForNew(restoredStoredName)
        if (dst.exists()) dst.delete()
        if (src.renameTo(dst)) return true
        return try {
            src.copyTo(dst, overwrite = true)
            src.delete()
            true
        } catch (_: Exception) {
            dst.delete()
            false
        }
    }

    fun deleteRecycledFile(recycledFileName: String) {
        if (recycledFileName.isBlank()) return
        recycleFileFor(recycledFileName).delete()
    }

    fun deleteMediaFile(storedName: String) {
        if (storedName.isBlank()) return
        val inLib = safeChildFile(libraryDir, storedName)
        if (inLib.exists()) inLib.delete()
        val inMedia = safeChildFile(mediaDir, storedName)
        if (inMedia.exists()) inMedia.delete()
    }

    suspend fun computeSha256ForFile(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun computeSha256ForUri(uri: Uri): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        val stream = context.contentResolver.openInputStream(uri) ?: return null
        stream.use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun totalPrivateBytes(): Long {
        val libBytes = libraryDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.sumOf { it.length() } ?: 0L
        val medBytes = mediaDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.sumOf { it.length() } ?: 0L
        return libBytes + medBytes
    }

    fun totalRecycleBinBytes(): Long {
        return recycleDir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }

    fun cleanStaleTempFiles() {
        listOf(libraryDir, mediaDir, sharedCacheDir).forEach { dir ->
            dir.listFiles()?.filter { it.isFile && it.name.endsWith(".tmp") }?.forEach { it.delete() }
        }
    }
}
