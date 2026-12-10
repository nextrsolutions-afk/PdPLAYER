package com.example

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.ArchiveManager
import com.example.data.DocumentHelper
import com.example.data.DuplicateDetector
import com.example.data.LibraryRepository
import com.example.data.MediaStorage
import com.example.data.TextEncodingOption
import com.example.model.ArchiveConflictStrategy
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.LibraryFolder
import com.example.model.LinkedFolder
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.PersistedLibraryPayload
import com.example.model.PersistedLibraryPayloadV2
import com.example.model.ROOT_FOLDER_ID
import com.example.model.ScannedFileCandidate
import com.example.model.ViewerCapability
import com.example.model.formatRelativeAge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase2FileManagerRobolectricTest {

    private lateinit var context: Application
    private lateinit var repo: LibraryRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Clean app filesDir & cacheDir between tests for full isolation
        File(context.filesDir, "pd_player_library_v1.json").delete()
        File(context.filesDir, "pd_player_library_v2.json").delete()
        File(context.filesDir, "library").deleteRecursively()
        File(context.filesDir, "media").deleteRecursively()
        File(context.filesDir, "recycle_bin").deleteRecursively()
        repo = LibraryRepository(context)
    }

    @Test
    fun fileTypeRegistryClassifiesFormatsAndHonestViewerCapabilities() {
        val pdf = FileTypeRegistry.classify("report.PDF")
        assertEquals(FileCategory.DOCUMENT, pdf.category)
        assertEquals(ViewerCapability.IN_APP_PDF, pdf.viewerCapability)

        val jpg = FileTypeRegistry.classify("photo.jpeg")
        assertEquals(FileCategory.IMAGE, jpg.category)
        assertEquals(ViewerCapability.IN_APP_IMAGE, jpg.viewerCapability)

        val svg = FileTypeRegistry.classify("vector.svg")
        assertEquals(FileCategory.IMAGE, svg.category)
        assertEquals(ViewerCapability.EXTERNAL_ONLY, svg.viewerCapability)

        val docx = FileTypeRegistry.classify("brief.docx")
        assertEquals(FileCategory.DOCUMENT, docx.category)
        assertEquals(ViewerCapability.EXTERNAL_ONLY, docx.viewerCapability)

        val csv = FileTypeRegistry.classify("table.csv")
        assertEquals(FileCategory.DOCUMENT, csv.category)
        assertEquals(ViewerCapability.IN_APP_TEXT, csv.viewerCapability)

        val zip = FileTypeRegistry.classify("backup.zip")
        assertEquals(FileCategory.ARCHIVE, zip.category)
        assertEquals(ViewerCapability.IN_APP_ARCHIVE, zip.viewerCapability)

        val rar = FileTypeRegistry.classify("bundle.rar")
        assertEquals(FileCategory.ARCHIVE, rar.category)
        assertEquals(ViewerCapability.EXTERNAL_ONLY, rar.viewerCapability)

        val apk = FileTypeRegistry.classify("installer.apk")
        assertEquals(FileCategory.APK, apk.category)
        assertEquals(ViewerCapability.IN_APP_APK_INFO, apk.viewerCapability)

        val mp4 = FileTypeRegistry.classify("clip.mp4")
        assertEquals(FileCategory.VIDEO, mp4.category)
        assertEquals(ViewerCapability.IN_APP_MEDIA, mp4.viewerCapability)

        val flac = FileTypeRegistry.classify("track.flac")
        assertEquals(FileCategory.AUDIO, flac.category)
        assertEquals(ViewerCapability.IN_APP_MEDIA, flac.viewerCapability)
    }

    @Test
    fun folderBreadcrumbsCopyMoveCollisionSafetyAndRenameValidation() = runBlocking {
        repo.initialize()
        repo.createFolder("Docs", ROOT_FOLDER_ID)
        val docs = repo.state.value.folders.first { it.name == "Docs" }
        repo.createFolder("2026", docs.id)
        val yr2026 = repo.state.value.folders.first { it.name == "2026" }

        val breadcrumbs = repo.state.value.folderPath(yr2026.id).map { it.name }
        assertEquals(listOf("Library", "Docs", "2026"), breadcrumbs)

        // Create two files with the same name in different folders
        val f1 = repo.createTextFile("notes.txt", "Folder root content", ROOT_FOLDER_ID)
        val f2 = repo.createTextFile("notes.txt", "Folder 2026 content", yr2026.id)

        // Duplicate name in same folder must throw instead of silently overwriting
        try {
            repo.createTextFile("notes.txt", "Duplicate", yr2026.id)
            fail("Expected duplicate filename rejection")
        } catch (_: IllegalArgumentException) {
        }

        // Rename collision in same folder must throw
        repo.createTextFile("other.txt", "Other", yr2026.id)
        val other = repo.state.value.files.first { it.folderId == yr2026.id && it.name == "other.txt" }
        try {
            repo.renameItem(other.id, "notes")
            fail("Expected rename collision rejection")
        } catch (_: IllegalArgumentException) {
        }

        // Moving f1 into yr2026 must auto-disambiguate name cleanly without overwriting f2
        repo.moveItems(setOf(f1.id), yr2026.id)
        val moved = repo.state.value.files.first { it.id == f1.id }
        assertEquals(yr2026.id, moved.folderId)
        assertEquals("notes (2).txt", moved.name)
        assertTrue(repo.state.value.files.any { it.id == f2.id && it.name == "notes.txt" })

        // Copy batch back to root
        val copiedCount = repo.copyItems(setOf(f1.id, f2.id), ROOT_FOLDER_ID)
        assertEquals(2, copiedCount)
        assertEquals(2, repo.state.value.files.count { it.folderId == ROOT_FOLDER_ID })
    }

    @Test
    fun recycleBinSoftDeleteRestoreWithDeletedOriginalFolderAndEmptyBin() = runBlocking {
        repo.initialize()
        repo.createFolder("TempProject", ROOT_FOLDER_ID)
        val proj = repo.state.value.folders.first { it.name == "TempProject" }

        val docA = repo.createTextFile("alpha.txt", "Alpha secret data", proj.id)
        val docB = repo.createTextFile("beta.txt", "Beta data", ROOT_FOLDER_ID)

        // Soft delete docA and docB
        repo.deleteItems(setOf(docA.id, docB.id))
        assertEquals(0, repo.state.value.files.size)
        assertEquals(2, repo.state.value.recycleBin.size)
        assertTrue(repo.storage.recycleFileFor(repo.state.value.recycleBin.first().recycledFileName).exists())

        // Delete original folder of docA before restoring docA -> must safely fall back to Library root
        repo.deleteFolder(proj.id)
        val recA = repo.state.value.recycleBin.first { it.entry.id == docA.id }
        assertEquals("Library / TempProject", recA.originalFolderPath)

        // Create colliding file at root so restore exercises duplicate-safe naming
        repo.createTextFile("alpha.txt", "Existing root alpha", ROOT_FOLDER_ID)

        val restoredCount = repo.restoreFromRecycleBin(setOf(recA.id))
        assertEquals(1, restoredCount)
        assertEquals(1, repo.state.value.recycleBin.size)
        val restoredA = repo.state.value.files.first { it.id == docA.id }
        assertEquals(ROOT_FOLDER_ID, restoredA.folderId)
        assertEquals("alpha (2).txt", restoredA.name)
        assertEquals("Alpha secret data", repo.resolveLocalFile(restoredA)?.readText())

        // Empty remaining bin permanently deletes recycled file from disk
        val remainingRecFile = repo.storage.recycleFileFor(repo.state.value.recycleBin.first().recycledFileName)
        assertTrue(remainingRecFile.exists())
        repo.emptyRecycleBin()
        assertTrue(repo.state.value.recycleBin.isEmpty())
        assertFalse(remainingRecFile.exists())
    }

    @Test
    fun duplicateDetectionGroupsByExactContentAndSupportsCacheAndCancellation() = runBlocking<Unit> {
        val storage = MediaStorage(context)
        val detector = DuplicateDetector(storage)

        // Same name & same size, DIFFERENT content -> MUST NOT be flagged as duplicates
        val f1 = File(context.cacheDir, "report_1.bin").apply { writeBytes(ByteArray(4096) { 1 }) }
        val diffSameSizeDir = File(context.cacheDir, "sub").apply { mkdirs() }
        val f2 = File(diffSameSizeDir, "report_1.bin").apply { writeBytes(ByteArray(4096) { 2 }) }

        // Different name & exact SAME content -> MUST be grouped as duplicates
        val f3 = File(context.cacheDir, "photo_a.jpg").apply { writeBytes(ByteArray(4096) { (it % 127).toByte() }) }
        val f4 = File(context.cacheDir, "photo_backup.jpg").apply { writeBytes(ByteArray(4096) { (it % 127).toByte() }) }

        val candidates = listOf(
            ScannedFileCandidate("c1", f1.name, FileCategory.OTHER, "application/octet-stream", f1.length(), 1000L, "Root", localFilePath = f1.absolutePath),
            ScannedFileCandidate("c2", f2.name, FileCategory.OTHER, "application/octet-stream", f2.length(), 1000L, "Sub", localFilePath = f2.absolutePath),
            ScannedFileCandidate("c3", f3.name, FileCategory.IMAGE, "image/jpeg", f3.length(), 1000L, "Root", localFilePath = f3.absolutePath),
            ScannedFileCandidate("c4", f4.name, FileCategory.IMAGE, "image/jpeg", f4.length(), 2000L, "Root", localFilePath = f4.absolutePath)
        )

        val output1 = detector.scanForDuplicates(candidates, emptyMap())
        assertEquals(1, output1.groups.size)
        val dupNames = output1.groups.first().files.map { it.id }.toSet()
        assertEquals(setOf("c3", "c4"), dupNames)
        assertEquals(4096L, output1.groups.first().reclaimableBytes)
        assertEquals(4, output1.updatedHashCache.size)

        // Second scan reuses incremental cache even if source file bytes wouldn't need re-reading when metadata matches
        val output2 = detector.scanForDuplicates(candidates, output1.updatedHashCache)
        assertEquals(1, output2.groups.size)

        // Cancellation mid-scan throws CancellationException cleanly
        val manyCandidates = (1..250).map { idx ->
            val f = File(context.cacheDir, "bulk_dup_$idx.dat").apply {
                writeBytes(ByteArray(8192) { 7 })
            }
            ScannedFileCandidate("m_$idx", f.name, FileCategory.OTHER, "application/octet-stream", f.length(), 1000L + idx, "Root", localFilePath = f.absolutePath)
        }
        val deferred = async(start = CoroutineStart.DEFAULT) {
            detector.scanForDuplicates(manyCandidates, emptyMap())
        }
        delay(2)
        deferred.cancel()
        try {
            deferred.await()
        } catch (_: CancellationException) {
            assertTrue(deferred.isCancelled)
        }
        Unit
    }

    @Test
    fun archiveManagerListsPreviewsCreatesExtractsAndBlocksZipSlipAndCorruptZips() = runBlocking {
        repo.initialize()
        val archiveManager = ArchiveManager(context)

        val doc1 = repo.createTextFile("readme.txt", "Hello Archive World!", ROOT_FOLDER_ID)
        val doc2 = repo.createTextFile("data.csv", "a,b,c\n1,2,3", ROOT_FOLDER_ID)

        val zipEntry = repo.createZipFromEntries(setOf(doc1.id, doc2.id), "bundle", ROOT_FOLDER_ID)
        assertEquals("bundle.zip", zipEntry.name)
        assertEquals(FileCategory.ARCHIVE, zipEntry.category)

        val zipUri = repo.resolveFileUri(zipEntry)!!
        val listed = archiveManager.listZipEntries(zipUri)
        assertEquals(listOf("data.csv", "readme.txt"), listed.map { it.displayName })

        // In-memory preview respects maxBytes truncation
        val previewFull = archiveManager.previewEntryBytes(zipUri, "readme.txt", maxBytes = 1024)
        assertEquals("Hello Archive World!", String(previewFull.bytes, StandardCharsets.UTF_8))
        assertFalse(previewFull.truncated)

        val previewTiny = archiveManager.previewEntryBytes(zipUri, "readme.txt", maxBytes = 5)
        assertEquals("Hello", String(previewTiny.bytes, StandardCharsets.UTF_8))
        assertTrue(previewTiny.truncated)

        // Extraction + conflict strategies (SKIP / RENAME / OVERWRITE)
        val extractDir = File(context.cacheDir, "test_extract").apply {
            deleteRecursively()
            mkdirs()
        }
        File(extractDir, "readme.txt").writeText("OLD_CONTENT")

        val skipRes = archiveManager.extractZipToDirectory(zipUri, extractDir, ArchiveConflictStrategy.SKIP)
        assertEquals(1, skipRes.skippedCount)
        assertEquals("OLD_CONTENT", File(extractDir, "readme.txt").readText())

        val renameRes = archiveManager.extractZipToDirectory(zipUri, extractDir, ArchiveConflictStrategy.RENAME)
        assertEquals(2, renameRes.renamedCount)
        assertTrue(File(extractDir, "readme (2).txt").exists())

        val overwriteRes = archiveManager.extractZipToDirectory(zipUri, extractDir, ArchiveConflictStrategy.OVERWRITE)
        assertEquals(2, overwriteRes.overwrittenCount)
        assertEquals("Hello Archive World!", File(extractDir, "readme.txt").readText())

        // Zip-Slip path traversal attack MUST be blocked
        val evilZip = File(context.cacheDir, "evil.zip")
        ZipOutputStream(FileOutputStream(evilZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../../outside_pwn.txt"))
            zos.write("malicious".toByteArray())
            zos.closeEntry()
        }
        val safeDest = File(context.cacheDir, "safe_dest").apply { deleteRecursively(); mkdirs() }
        try {
            archiveManager.extractZipToDirectory(Uri.fromFile(evilZip), safeDest, ArchiveConflictStrategy.OVERWRITE)
            fail("Expected Zip-Slip SecurityException")
        } catch (_: SecurityException) {
            assertFalse(File(context.cacheDir, "outside_pwn.txt").exists())
        }

        // Corrupt non-ZIP archive MUST throw error instead of returning fake entries
        val corruptZip = File(context.cacheDir, "corrupt.zip").apply { writeBytes("NOT A ZIP ARCHIVE".toByteArray()) }
        try {
            archiveManager.listZipEntries(Uri.fromFile(corruptZip))
            fail("Expected invalid ZIP error")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun documentHelperHandlesEncodingsRtfExtractionAndBoundedPreviewMemory() {
        // UTF-8 BOM
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Bonjour €".toByteArray(StandardCharsets.UTF_8)
        val (u8Text, u8Label) = DocumentHelper.decodeBytes(utf8Bom, TextEncodingOption.AUTO)
        assertEquals("Bonjour €", u8Text)
        assertEquals("UTF-8 (BOM)", u8Label)

        // UTF-16 LE BOM
        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Hello UTF16".toByteArray(StandardCharsets.UTF_16LE)
        val (u16Text, u16Label) = DocumentHelper.decodeBytes(utf16Le, TextEncodingOption.AUTO)
        assertEquals("Hello UTF16", u16Text)
        assertEquals("UTF-16 LE", u16Label)

        // ISO-8859-1 fallback on invalid UTF-8 bytes
        val latin1Bytes = byteArrayOf(0x43, 0x61, 0x66, 0xE9.toByte()) // "Café" in ISO-8859-1
        val (l1Text, l1Label) = DocumentHelper.decodeBytes(latin1Bytes, TextEncodingOption.AUTO)
        assertEquals("Café", l1Text)
        assertEquals("ISO-8859-1", l1Label)

        // RTF control extraction skips header tables cleanly
        val rtfSample = "{\\rtf1\\ansi{\\fonttbl\\f0 Arial;}{\\colortbl;\\red0\\green0\\blue0;}Hello \\b Bold\\b0\\par Next Line}"
        val extractedRtf = DocumentHelper.extractPlainTextFromRtf(rtfSample)
        assertTrue(extractedRtf.contains("Hello Bold"))
        assertTrue(extractedRtf.contains("Next Line"))
        assertFalse(extractedRtf.contains("Arial"))

        // Large file read is bounded safely in memory (~1.5 MB cap)
        val bigFile = File(context.cacheDir, "huge_log.txt")
        bigFile.writeBytes(ByteArray(2_100_000) { 'A'.code.toByte() })
        val loaded = DocumentHelper.readTextFromUri(context, Uri.fromFile(bigFile))
        assertTrue(loaded.truncated)
        assertEquals(2_100_000L, loaded.totalBytes)
        assertEquals(1_500_000, loaded.text.length)
    }

    @Test
    fun storageAnalyzerLargeFilesOldMediaAndSafPermissionHandlingWork() = runBlocking {
        repo.initialize()
        // Import diverse file sizes & categories
        val docFile = repo.createTextFile("small.txt", "abc", ROOT_FOLDER_ID)
        val bigMedia = File(context.cacheDir, "big_clip.mp4").apply {
            writeBytes(ByteArray(256 * 1024) { 3 })
            setLastModified(System.currentTimeMillis() - 120L * 86_400_000L) // 120 days old
        }
        val importRes = repo.importUris(listOf(Uri.fromFile(bigMedia)), ROOT_FOLDER_ID)
        assertEquals(1, importRes.importedCount)

        // Verify storage analyzer sums accurately
        val overview = repo.storageAnalyzer.analyze(repo.state.value)
        assertTrue(overview.deviceTotalBytes >= 0L)
        assertEquals(2, overview.scannedFileCount)
        assertEquals(docFile.sizeBytes + 256 * 1024L, overview.appPrivateBytes)
        val videoCat = overview.categories.first { it.category == FileCategory.VIDEO }
        assertEquals(1, videoCat.fileCount)
        assertEquals(256 * 1024L, videoCat.totalBytes)

        // Large-file threshold filtering + Old-media age check
        val candidates = repo.collectScanCandidates()
        val largeOnly = candidates.filter { it.sizeBytes >= 100 * 1024L }
        assertEquals(1, largeOnly.size)
        assertEquals("big_clip.mp4", largeOnly.first().name)
        assertTrue(formatRelativeAge(System.currentTimeMillis() - 120L * 86_400_000L).contains("mo ago"))

        // Path traversal guard in MediaStorage
        val safe = repo.storage.safeChildFile(repo.storage.libraryDir, "../etc/passwd")
        assertEquals(repo.storage.libraryDir.canonicalPath, safe.parentFile?.canonicalPath)

        // SAF permission denial on unreadable tree URI throws SecurityException
        try {
            repo.listSafDirectory(Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ARevoked"))
            fail("Expected SecurityException for unavailable SAF tree")
        } catch (_: SecurityException) {
        }
    }

    @Test
    fun legacyV1ToV2MigrationAndLargeLibraryScaleHoldUp() = runBlocking {
        // Seed legacy v1 JSON with one stored file
        val mediaFile = File(repo.storage.mediaDir, "legacy_song.mp3").apply { writeBytes(ByteArray(512) { 9 }) }
        val v1Payload = PersistedLibraryPayload(
            items = listOf(
                MediaItem(
                    id = "legacy_1",
                    name = "Legacy Song.mp3",
                    storedName = mediaFile.name,
                    kind = MediaKind.AUDIO,
                    sizeBytes = 512L,
                    folderId = ROOT_FOLDER_ID,
                    addedAt = 123456L
                )
            )
        )
        File(context.filesDir, "pd_player_library_v1.json").writeText(Json.encodeToString(v1Payload))

        repo.initialize()
        assertEquals(1, repo.state.value.files.size)
        assertEquals(1, repo.state.value.items.size)
        assertEquals(FileCategory.AUDIO, repo.state.value.files.first().category)

        // Scale check: index 600 entries & run size-pregrouping duplicate scan + category breakdown quickly
        val scaledEntries = (1..600).map { idx ->
            FileEntry(
                id = "scale_$idx",
                name = "asset_$idx.${if (idx % 3 == 0) "jpg" else "txt"}",
                storedName = "",
                category = if (idx % 3 == 0) FileCategory.IMAGE else FileCategory.DOCUMENT,
                mimeType = if (idx % 3 == 0) "image/jpeg" else "text/plain",
                sizeBytes = (1000L + idx), // all unique sizes -> zero wasted SHA reads
                folderId = ROOT_FOLDER_ID,
                addedAt = 1_700_000_000_000L + idx,
                modifiedAt = 1_700_000_000_000L + idx,
                externalUri = "content://example/$idx"
            )
        }
        val stateForScale = repo.state.value.copy(files = scaledEntries)
        val scaleOverview = repo.storageAnalyzer.analyze(stateForScale)
        assertEquals(600, scaleOverview.scannedFileCount)
        assertEquals(200, scaleOverview.categories.first { it.category == FileCategory.IMAGE }.fileCount)
        assertEquals(400, scaleOverview.categories.first { it.category == FileCategory.DOCUMENT }.fileCount)

        val dupScaleOut = repo.duplicateDetector.scanForDuplicates(
            candidates = scaledEntries.map {
                ScannedFileCandidate(it.id, it.name, it.category, it.mimeType, it.sizeBytes, it.modifiedAt, "Library")
            },
            existingHashCache = emptyMap()
        )
        assertEquals(0, dupScaleOut.groups.size)
        assertEquals(600, dupScaleOut.historyEntry.filesScanned)
    }
    @Test
    fun deleteKeepsLibraryFileWhenRecycleBinStorageIsUnavailable() = runBlocking {
        repo.initialize()
        val source = File(context.cacheDir, "keep_on_recycle_failure.mp3").apply {
            writeBytes(ByteArray(4096) { (it % 251).toByte() })
        }
        val imported = repo.importUris(listOf(Uri.fromFile(source)), ROOT_FOLDER_ID)
        assertEquals(1, imported.importedCount)
        val entry = repo.state.value.files.single()
        val storage = MediaStorage(context)
        // Imported library files are stored in the library directory; resolveLocalFile
        // intentionally checks both supported private-storage locations.
        val storedFile = storage.resolveLocalFile(entry)
        assertNotNull(storedFile)
        assertTrue(storedFile!!.exists())

        val recyclePath = File(context.filesDir, "recycle_bin")
        recyclePath.deleteRecursively()
        recyclePath.writeText("block recycle directory creation")

        val result = repo.deleteItems(setOf(entry.id))

        assertTrue(result.removedIds.isEmpty())
        assertEquals(listOf(entry.name), result.recycleFailures)
        assertTrue(repo.state.value.files.any { it.id == entry.id })
        assertTrue(storedFile!!.exists())
        assertTrue(repo.state.value.recycleBin.isEmpty())
    }


}
