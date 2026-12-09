package com.example.data

import android.content.Context
import android.net.Uri
import com.example.model.ArchiveConflictStrategy
import com.example.model.ArchiveEntryItem
import com.example.model.ArchiveProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ZipExtractResult(
    val extractedFiles: List<File>,
    val skippedCount: Int,
    val overwrittenCount: Int,
    val renamedCount: Int
)

data class ArchivePreviewData(
    val entryPath: String,
    val bytes: ByteArray,
    val truncated: Boolean
)

class ArchiveManager(private val context: Context) {

    suspend fun listZipEntries(uri: Uri): List<ArchiveEntryItem> = withContext(Dispatchers.IO) {
        val entries = mutableListOf<ArchiveEntryItem>()
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open archive file.")
        stream.use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    currentCoroutineContext().ensureActive()
                    val cleanName = entry.name.trimStart('/')
                    if (cleanName.isNotEmpty()) {
                        entries.add(
                            ArchiveEntryItem(
                                entryPath = entry.name,
                                displayName = cleanName.trimEnd('/'),
                                isDirectory = entry.isDirectory,
                                compressedSize = entry.compressedSize.coerceAtLeast(0L),
                                uncompressedSize = entry.size.coerceAtLeast(0L),
                                modifiedAt = entry.time.coerceAtLeast(0L),
                                crc = entry.crc
                            )
                        )
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        if (entries.isEmpty()) {
            // Distinguish valid empty zip vs corrupted non-zip stream by checking PK header
            context.contentResolver.openInputStream(uri)?.use { check ->
                val header = ByteArray(4)
                val read = check.read(header)
                val isZipHeader = read >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
                if (!isZipHeader) {
                    throw IllegalArgumentException("Not a valid ZIP archive.")
                }
            }
        }
        entries.sortedWith(compareBy<ArchiveEntryItem> { !it.isDirectory }.thenBy { it.displayName.lowercase() })
    }

    suspend fun previewEntryBytes(
        uri: Uri,
        entryPath: String,
        maxBytes: Int = 512 * 1024
    ): ArchivePreviewData = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open archive file.")
        stream.use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    currentCoroutineContext().ensureActive()
                    if (entry.name == entryPath) {
                        if (entry.isDirectory) {
                            throw IllegalArgumentException("Cannot preview a directory.")
                        }
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var truncated = false
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = zip.read(buf)
                            if (read <= 0) break
                            if (out.size() < maxBytes) {
                                val take = minOf(read, maxBytes - out.size())
                                out.write(buf, 0, take)
                                if (take < read) {
                                    truncated = true
                                    break
                                }
                            } else {
                                truncated = true
                                break
                            }
                        }
                        return@withContext ArchivePreviewData(
                            entryPath = entryPath,
                            bytes = out.toByteArray(),
                            truncated = truncated
                        )
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        throw IllegalStateException("Archive entry not found.")
    }

    suspend fun extractZipToDirectory(
        uri: Uri,
        destDir: File,
        conflictStrategy: ArchiveConflictStrategy,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): ZipExtractResult = withContext(Dispatchers.IO) {
        if (!destDir.exists()) destDir.mkdirs()
        val destCanonical = destDir.canonicalPath

        val total = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            try {
                ZipFile(File(uri.path!!)).use { zf ->
                    zf.entries().asSequence().count { !it.isDirectory }
                }
            } catch (_: Exception) {
                0
            }
        } else {
            0
        }

        val extractedFiles = mutableListOf<File>()
        var skipped = 0
        var overwritten = 0
        var renamed = 0
        var processed = 0
        var totalExtractedBytes = 0L

        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open archive file.")
        stream.use { raw ->
            var compressedBytesRead = 0L
            val countingRaw = object : java.io.FilterInputStream(raw) {
                override fun read(): Int {
                    val b = super.read()
                    if (b >= 0) compressedBytesRead++
                    return b
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(b, off, len)
                    if (n > 0) compressedBytesRead += n
                    return n
                }
            }
            ZipInputStream(countingRaw.buffered()).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    currentCoroutineContext().ensureActive()
                    if (!entry.isDirectory) {
                        processed++
                        onProgress(
                            ArchiveProgress(
                                isRunning = true,
                                processedEntries = processed,
                                totalEntries = if (total > 0) total.coerceAtLeast(processed) else 0,
                                currentEntry = entry.name
                            )
                        )
                        val rel = entry.name.trimStart('/', '\\')
                        val candidate = File(destDir, rel)
                        val candCanonical = candidate.canonicalPath
                        if (candCanonical != destCanonical &&
                            !candCanonical.startsWith(destCanonical + File.separator)
                        ) {
                            throw SecurityException("Blocked unsafe archive path: ${entry.name}")
                        }

                        var target = candidate
                        var shouldWrite = true
                        if (target.exists()) {
                            when (conflictStrategy) {
                                ArchiveConflictStrategy.SKIP -> {
                                    skipped++
                                    shouldWrite = false
                                }
                                ArchiveConflictStrategy.OVERWRITE -> {
                                    overwritten++
                                }
                                ArchiveConflictStrategy.RENAME -> {
                                    target = uniqueSiblingFile(candidate)
                                    renamed++
                                }
                            }
                        }

                        if (shouldWrite) {
                            target.parentFile?.let { if (!it.exists()) it.mkdirs() }
                            val temp = File(target.parentFile, "${target.name}.extract.tmp")
                            val compressedHint = entry.compressedSize
                            val entryStartCompressedOffset = compressedBytesRead
                            var entryBytes = 0L
                            try {
                                FileOutputStream(temp).use { out ->
                                    val buffer = ByteArray(32 * 1024)
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val read = zip.read(buffer)
                                        if (read <= 0) break
                                        entryBytes += read
                                        totalExtractedBytes += read
                                        if (totalExtractedBytes > MAX_EXTRACT_BYTES) {
                                            throw IllegalStateException("Extraction stopped: archive exceeds safe 2 GB size limit.")
                                        }
                                        if (entryBytes > ZIP_BOMB_CHECK_THRESHOLD) {
                                            val observedCompressed = (compressedBytesRead - entryStartCompressedOffset).coerceAtLeast(1L)
                                            val divisor = if (compressedHint > 0L) compressedHint else observedCompressed
                                            if (entryBytes / divisor > MAX_COMPRESSION_RATIO) {
                                                throw SecurityException("Extraction stopped: suspicious compression ratio detected in ${entry.name}.")
                                            }
                                        }
                                        out.write(buffer, 0, read)
                                    }
                                    out.fd.sync()
                                }
                                AtomicFileOps.replaceTargetWithTemp(temp, target)
                                extractedFiles.add(target)
                            } catch (e: Exception) {
                                temp.delete()
                                throw e
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        onProgress(ArchiveProgress(isRunning = false, processedEntries = processed, totalEntries = processed))
        ZipExtractResult(
            extractedFiles = extractedFiles,
            skippedCount = skipped,
            overwrittenCount = overwritten,
            renamedCount = renamed
        )
    }

    suspend fun createZipFromSources(
        sources: List<Pair<String, Uri>>,
        outputFile: File,
        onProgress: (ArchiveProgress) -> Unit = {}
    ): Long = withContext(Dispatchers.IO) {
        if (sources.isEmpty()) throw IllegalArgumentException("Select at least one file to compress.")
        outputFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val temp = File(outputFile.parentFile, "${outputFile.name}.tmp")
        val usedNames = HashSet<String>()

        try {
            FileOutputStream(temp).use { fos ->
                val bufferedFos = fos.buffered()
                val zos = ZipOutputStream(bufferedFos)
                try {
                    sources.forEachIndexed { idx, (rawName, uri) ->
                        currentCoroutineContext().ensureActive()
                        onProgress(
                            ArchiveProgress(
                                isRunning = true,
                                processedEntries = idx + 1,
                                totalEntries = sources.size,
                                currentEntry = rawName
                            )
                        )
                        val cleanName = uniqueZipEntryName(
                            rawName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "file_$idx" },
                            usedNames
                        )
                        usedNames.add(cleanName.lowercase())
                        val entry = ZipEntry(cleanName)
                        zos.putNextEntry(entry)
                        val input = context.contentResolver.openInputStream(uri)
                            ?: throw IllegalStateException("Cannot read $rawName")
                        input.use { stream ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = stream.read(buf)
                                if (read <= 0) break
                                zos.write(buf, 0, read)
                            }
                        }
                        zos.closeEntry()
                    }
                    zos.finish()
                    bufferedFos.flush()
                    fos.fd.sync()
                } finally {
                    zos.close()
                }
            }
            AtomicFileOps.replaceTargetWithTemp(temp, outputFile)
            onProgress(ArchiveProgress(isRunning = false, processedEntries = sources.size, totalEntries = sources.size))
            outputFile.length()
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    private fun uniqueSiblingFile(file: File): File {
        val parent = file.parentFile ?: return file
        val name = file.name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var idx = 2
        while (true) {
            val candidate = File(parent, "$base ($idx)$ext")
            if (!candidate.exists()) return candidate
            idx++
        }
    }

    private fun uniqueZipEntryName(name: String, usedLower: Set<String>): String {
        if (name.lowercase() !in usedLower) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var idx = 2
        while (true) {
            val cand = "$base ($idx)$ext"
            if (cand.lowercase() !in usedLower) return cand
            idx++
        }
    }

    companion object {
        private const val MAX_EXTRACT_BYTES = 2L * 1024L * 1024L * 1024L
        private const val ZIP_BOMB_CHECK_THRESHOLD = 16L * 1024L * 1024L
        private const val MAX_COMPRESSION_RATIO = 120L
    }
}
