package com.example

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceFileIndex
import com.example.data.DeviceStorageScanner
import com.example.data.LibraryRepository
import com.example.data.StoragePermissionHelper
import com.example.model.DeviceCollectionFilter
import com.example.model.DocumentSubType
import com.example.model.FileCategory
import com.example.model.FileTypeRegistry
import com.example.model.MediaKind
import com.example.model.SortDirection
import com.example.model.SortField
import kotlinx.coroutines.runBlocking
import org.junit.After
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
import java.io.RandomAccessFile
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceStorageDiscoveryRobolectricTest {

    private lateinit var context: Application
    private lateinit var sharedRoot: File
    private lateinit var repo: LibraryRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StoragePermissionHelper.testPermissionOverride = null
        context.getSharedPreferences("pd_player_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        context.getDatabasePath("pd_player_device_index.db").delete()
        File(context.filesDir, "pd_player_library_v1.json").delete()
        File(context.filesDir, "pd_player_library_v2.json").delete()
        File(context.filesDir, "library").deleteRecursively()
        File(context.filesDir, "media").deleteRecursively()
        File(context.filesDir, "recycle_bin").deleteRecursively()

        sharedRoot = Files.createTempDirectory("pd_player_shared_${System.nanoTime()}").toFile().apply {
            mkdirs()
        }
        repo = LibraryRepository(context, rootsProvider = { listOf(sharedRoot) })
    }

    @After
    fun tearDown() {
        StoragePermissionHelper.testPermissionOverride = null
        sharedRoot.deleteRecursively()
        context.getDatabasePath("pd_player_device_index.db").delete()
    }

    @Test
    fun permissionLifecycleDeniedGrantedRevokedAndSettingsIntentWork() = runBlocking {
        // 1. Initial ungranted state + private library file creation
        StoragePermissionHelper.testPermissionOverride = false
        repo.initialize()
        val initialStatus = repo.state.value.permissionStatus
        assertFalse(initialStatus.isGranted)
        assertTrue(initialStatus.requiresAllFilesSettings)
        assertTrue(initialStatus.shouldShowRationale)

        val settingsIntent = StoragePermissionHelper.buildPermissionSettingsIntent(context)
        assertTrue(
            settingsIntent.action == Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION ||
                settingsIntent.action == Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION ||
                settingsIntent.action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        )

        // Private imported item must remain intact across revocation cycles
        val privateEntry = repo.createTextFile("private_note", "keep safe")

        // 2. Denied after explicit request
        val deniedStatus = repo.refreshStoragePermissionStatus(wasExplicitRequest = true)
        assertFalse(deniedStatus.isGranted)
        assertEquals("Permission denied", deniedStatus.statusLabel)

        // 3. Granted + auto discovery scan
        File(sharedRoot, "Downloads").mkdirs()
        File(sharedRoot, "Downloads/report.pdf").writeText("pdf-data")
        StoragePermissionHelper.testPermissionOverride = true
        val grantedStatus = repo.refreshStoragePermissionStatus(wasExplicitRequest = false)
        assertTrue(grantedStatus.isGranted)
        assertFalse(grantedStatus.shouldShowRationale)
        assertEquals("All-files access granted", grantedStatus.statusLabel)

        val stats = repo.scanDeviceStorage(incremental = false)
        assertEquals(1, stats.totalFiles)
        assertEquals(1, repo.queryDeviceFilesPage().second)

        // 4. Revoked -> clears indexed external cache safely while preserving private library
        StoragePermissionHelper.testPermissionOverride = false
        val revokedStatus = repo.refreshStoragePermissionStatus(wasExplicitRequest = false)
        assertFalse(revokedStatus.isGranted)
        assertEquals("Storage access revoked", revokedStatus.statusLabel)
        assertEquals(0, repo.state.value.deviceStats.totalFiles)
        assertEquals(0, repo.deviceIndex.queryStats().totalFiles)
        assertNotNull(repo.findFileEntryById(privateEntry.id))
    }

    @Test
    fun automaticDiscoveryCategorizesAllRequestedFormatsAndCollections() = runBlocking {
        StoragePermissionHelper.testPermissionOverride = true
        repo.initialize()

        val dlDir = File(sharedRoot, "Download").apply { mkdirs() }
        val docsDir = File(sharedRoot, "Documents").apply { mkdirs() }
        val mediaDir = File(sharedRoot, "Media").apply { mkdirs() }
        val pkgDir = File(sharedRoot, "Packages").apply { mkdirs() }

        File(mediaDir, "clip.mp4").writeText("v")
        File(mediaDir, "movie.mkv").writeText("v2")
        File(mediaDir, "photo.jpg").writeText("img1")
        File(mediaDir, "diagram.png").writeText("img2")
        File(mediaDir, "song.mp3").writeText("a1")
        File(mediaDir, "lossless.flac").writeText("a2")

        File(docsDir, "manual.pdf").writeText("p1")
        File(docsDir, "contract.doc").writeText("w1")
        File(docsDir, "proposal.docx").writeText("w2")
        File(docsDir, "ledger.xls").writeText("e1")
        File(docsDir, "budget.xlsx").writeText("e2")
        File(docsDir, "slides.ppt").writeText("pp1")
        File(docsDir, "deck.pptx").writeText("pp2")
        File(docsDir, "readme.txt").writeText("t1")
        File(docsDir, "notes.md").writeText("t2")
        File(docsDir, "table.csv").writeText("t3")

        File(pkgDir, "backup.zip").writeText("z1")
        File(pkgDir, "archive.rar").writeText("z2")
        File(pkgDir, "bundle.7z").writeText("z3")
        File(pkgDir, "installer.apk").writeText("apk")
        File(pkgDir, "firmware.bin").writeText("other")

        File(dlDir, "invoice.pdf").writeText("dl-pdf")

        // Create a >25MB large video file in Downloads cleanly using setLength
        val bigFile = File(dlDir, "large_recording.mp4")
        RandomAccessFile(bigFile, "rw").use { raf ->
            raf.setLength(DeviceFileIndex.DEFAULT_LARGE_FILE_BYTES + 1024L * 1024L)
        }

        val stats = repo.scanDeviceStorage(incremental = false)
        assertEquals(23, stats.totalFiles)
        assertEquals(2, stats.downloadsCount)

        // Collection queries
        assertEquals(3, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.VIDEOS).second)
        assertEquals(2, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.IMAGES).second)
        assertEquals(2, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.AUDIO).second)
        assertEquals(2, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.PDF).second)
        assertEquals(2, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.WORD).second)
        assertEquals(3, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.EXCEL).second)
        assertEquals(2, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.POWERPOINT).second)
        assertEquals(2, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.TEXT).second)
        assertEquals(3, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.ARCHIVES).second)
        assertEquals(1, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.APK).second)
        assertEquals(1, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.OTHER).second)
        assertEquals(2, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.DOWNLOADS).second)
        assertEquals(23, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.RECENT).second)
        assertEquals(1, repo.queryDeviceFilesPage(collection = DeviceCollectionFilter.LARGE).second)

        // Verify document subtype classification & honest viewer mapping
        assertEquals(DocumentSubType.WORD, FileTypeRegistry.documentSubTypeOf("proposal.docx"))
        assertEquals(DocumentSubType.EXCEL, FileTypeRegistry.documentSubTypeOf("budget.xlsx"))
        assertEquals(DocumentSubType.POWERPOINT, FileTypeRegistry.documentSubTypeOf("deck.pptx"))

        // Verify discovered video & audio feed Player media items directly without manual import
        val videos = repo.state.value.itemsFor(kind = MediaKind.VIDEO)
        val audio = repo.state.value.itemsFor(kind = MediaKind.AUDIO)
        assertEquals(3, videos.size)
        assertEquals(2, audio.size)
    }

    @Test
    fun protectedDirectoriesSkippedAndSymlinkLoopDoesNotHang() = runBlocking {
        StoragePermissionHelper.testPermissionOverride = true
        repo.initialize()

        val androidData = File(sharedRoot, "Android/data/com.other.app").apply { mkdirs() }
        File(androidData, "secret.txt").writeText("restricted")
        val androidObb = File(sharedRoot, "Android/obb/com.other.game").apply { mkdirs() }
        File(androidObb, "main.obb").writeText("restricted-obb")
        val thumbnails = File(sharedRoot, ".thumbnails").apply { mkdirs() }
        File(thumbnails, "cached.jpg").writeText("thumb")

        val normalDir = File(sharedRoot, "Docs").apply { mkdirs() }
        File(normalDir, "public.txt").writeText("visible")

        // Create symlink cycle back to sharedRoot (skip silently on filesystems lacking symlink permissions)
        try {
            Files.createSymbolicLink(File(normalDir, "loop_back").toPath(), sharedRoot.toPath())
        } catch (_: Exception) {
        }

        val stats = repo.scanDeviceStorage(incremental = false)
        assertEquals(1, stats.totalFiles)
        val indexed = repo.queryDeviceFilesPage().first
        assertEquals(1, indexed.size)
        assertEquals("public.txt", indexed.first().name)

        // Direct browser access into Android/data must report protected restriction instead of exposing files
        val protectedListing = repo.browseDeviceDirectory(androidData.absolutePath)
        assertTrue(protectedListing.isProtectedBlocked)
        assertTrue(protectedListing.directories.isEmpty())
        assertTrue(protectedListing.files.isEmpty())

        // Subdirectories under sharedRoot/Android must mark data & obb as protected and non-readable
        val androidListing = repo.browseDeviceDirectory(File(sharedRoot, "Android").absolutePath)
        assertFalse(androidListing.isProtectedBlocked)
        assertTrue(androidListing.directories.isNotEmpty())
        assertTrue(androidListing.directories.all { it.isProtected && !it.isReadable })
        assertTrue(androidListing.directories.none { !it.isProtected && it.isReadable })
    }

    @Test
    fun incrementalRescanUpdatesModifiedPrunesDeletedAndPreservesUserMetadata() = runBlocking {
        StoragePermissionHelper.testPermissionOverride = true
        repo.initialize()

        val folder = File(sharedRoot, "Work").apply { mkdirs() }
        val keepFile = File(folder, "handbook.pdf").apply { writeText("v1-pdf") }
        val editFile = File(folder, "notes.txt").apply { writeText("short") }
        val deleteFile = File(folder, "old.txt").apply { writeText("remove-me") }

        repo.scanDeviceStorage(incremental = false)
        assertEquals(3, repo.queryDeviceFilesPage().second)

        val keepEntry = repo.deviceIndex.queryByPath(keepFile.absolutePath)!!
        repo.toggleFavorite(keepEntry.id)
        repo.savePdfReadingState(keepEntry.id, page = 7, bookmarks = listOf(1, 7, 12))

        // Modify one file, remove one file, add one new file
        editFile.writeText("updated longer text content")
        editFile.setLastModified(System.currentTimeMillis() + 5000L)
        deleteFile.delete()
        File(folder, "added.mp3").writeText("audio-new")

        val updatedStats = repo.scanDeviceStorage(incremental = true)
        assertEquals(3, updatedStats.totalFiles)

        val afterEntries = repo.queryDeviceFilesPage(sortField = SortField.NAME, sortDirection = SortDirection.ASC).first
        assertEquals(listOf("added.mp3", "handbook.pdf", "notes.txt"), afterEntries.map { it.name })

        // Favorite and PDF state survived incremental rescan!
        val keptAfter = afterEntries.first { it.name == "handbook.pdf" }
        assertTrue(keptAfter.favorite)
        assertEquals(7, keptAfter.lastPdfPage)
        assertEquals(listOf(1, 7, 12), keptAfter.pdfBookmarks)
    }

    @Test
    fun paginationAndMultiFieldSortingHoldUpAt1500Files() = runBlocking {
        StoragePermissionHelper.testPermissionOverride = true
        repo.initialize()

        val massDir = File(sharedRoot, "ArchiveBatch").apply { mkdirs() }
        val baseTime = 1_700_000_000_000L
        for (i in 1..1500) {
            val ext = when (i % 3) {
                0 -> "txt"
                1 -> "pdf"
                else -> "jpg"
            }
            val file = File(massDir, "item_%04d.%s".format(i, ext))
            file.writeText("x".repeat(10 + (i % 90)))
            file.setLastModified(baseTime + i * 1000L)
        }

        val stats = repo.scanDeviceStorage(incremental = false)
        assertEquals(1500, stats.totalFiles)

        // Page 0, Page 1, Page 2 sorted by Name ASC
        val p0 = repo.queryDeviceFilesPage(sortField = SortField.NAME, sortDirection = SortDirection.ASC, limit = 50, offset = 0)
        val p1 = repo.queryDeviceFilesPage(sortField = SortField.NAME, sortDirection = SortDirection.ASC, limit = 50, offset = 50)
        assertEquals(1500, p0.second)
        assertEquals(50, p0.first.size)
        assertEquals(50, p1.first.size)
        assertTrue(p0.first.first().name.startsWith("item_0001."))
        assertTrue(p1.first.first().name.startsWith("item_0051."))
        assertTrue((p0.first.map { it.id } intersect p1.first.map { it.id }.toSet()).isEmpty())

        // Date DESC check
        val byDateDesc = repo.queryDeviceFilesPage(
            sortField = SortField.DATE_MODIFIED,
            sortDirection = SortDirection.DESC,
            limit = 5,
            offset = 0
        ).first
        assertTrue(byDateDesc.first().modifiedAt >= byDateDesc.last().modifiedAt)

        // Size DESC check
        val bySizeDesc = repo.queryDeviceFilesPage(
            sortField = SortField.SIZE,
            sortDirection = SortDirection.DESC,
            limit = 10,
            offset = 0
        ).first
        assertTrue(bySizeDesc.first().sizeBytes >= bySizeDesc.last().sizeBytes)

        // Type ASC check
        val byTypeAsc = repo.queryDeviceFilesPage(
            sortField = SortField.TYPE,
            sortDirection = SortDirection.ASC,
            limit = 50,
            offset = 0
        ).first
        assertTrue(byTypeAsc.isNotEmpty())
    }

    @Test
    fun deviceFileOperationsCollisionSafetySourceProviderAndStorageAnalyzerWork() = runBlocking {
        StoragePermissionHelper.testPermissionOverride = true
        repo.initialize()

        val sourceFolder = repo.createDeviceFolder(sharedRoot.absolutePath, "Projects")
        val targetFolder = repo.createDeviceFolder(sharedRoot.absolutePath, "Dest")
        val noteEntry = repo.createDeviceTextFile(sourceFolder.path, "alpha.txt", "hello world")
        assertTrue(noteEntry.isDeviceFile)
        assertNotNull(repo.resolveFileUri(noteEntry))

        // Duplicate name rejection on create and rename
        repo.createDeviceTextFile(sourceFolder.path, "beta.txt", "second")
        try {
            repo.renameDeviceEntry(noteEntry, "beta.txt")
            fail("Expected rename collision error")
        } catch (_: IllegalArgumentException) {
        }

        // Copy with safe auto-disambiguation
        assertEquals(1, repo.copyDeviceEntries(listOf(noteEntry), targetFolder.path))
        assertEquals(1, repo.copyDeviceEntries(listOf(noteEntry), targetFolder.path))
        val destListing = repo.browseDeviceDirectory(targetFolder.path)
        assertEquals(setOf("alpha.txt", "alpha (2).txt"), destListing.files.map { it.name }.toSet())

        // Move updates path and index cleanly + playable media URI check
        val audioFile = File(sourceFolder.path, "track.mp3").apply { writeText("mp3-bytes") }
        repo.scanDeviceStorage(incremental = true)
        val audioEntry = repo.deviceIndex.queryByPath(audioFile.absolutePath)!!
        assertEquals(1, repo.moveDeviceEntries(listOf(audioEntry), targetFolder.path))
        val movedEntry = repo.deviceIndex.queryByPath(File(targetFolder.path, "track.mp3").absolutePath)!!
        val mediaItem = movedEntry.toMediaItemOrNull()!!
        assertNotNull(repo.resolvePlayableUri(mediaItem))

        // Delete removes file from disk and deviceIndex
        assertEquals(1, repo.deleteDeviceEntries(listOf(movedEntry)))
        assertFalse(File(targetFolder.path, "track.mp3").exists())
        assertEquals(null, repo.deviceIndex.queryByPath(File(targetFolder.path, "track.mp3").absolutePath))

        // StorageAnalyzer includes device index stats and document subtype breakdown
        File(sharedRoot, "Download").mkdirs()
        File(sharedRoot, "Download/contract.pdf").writeText("pdf-dl")
        repo.scanDeviceStorage(incremental = true)
        val devStats = repo.deviceIndex.queryStats()
        val overview = repo.storageAnalyzer.analyze(
            libraryState = repo.state.value,
            deviceStats = devStats,
            recentDeviceFiles = repo.deviceIndex.queryTopRecent(5),
            largestDeviceFiles = repo.deviceIndex.queryTopLargest(5),
            hasAllFilesPermission = true
        )
        assertEquals(devStats.totalFiles, overview.deviceIndexedFiles)
        assertTrue(overview.downloadsCount >= 1)
        assertTrue(overview.documentSubtypes.any { it.subtype == DocumentSubType.PDF })
        assertTrue(overview.documentSubtypes.any { it.subtype == DocumentSubType.TEXT })
        assertTrue(overview.categories.any { it.category == FileCategory.DOCUMENT && it.fileCount > 0 })
    }
}
