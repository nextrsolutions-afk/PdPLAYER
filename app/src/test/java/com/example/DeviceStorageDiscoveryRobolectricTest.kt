package com.example

import android.app.Application
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.DevicePermissionHelper
import com.example.data.DeviceStorageScanner
import com.example.data.LibraryRepository
import com.example.data.LibraryState
import com.example.data.MediaStorage
import com.example.data.StorageAnalyzer
import com.example.data.StoragePermissionStatus
import com.example.model.DeviceDirectoryNode
import com.example.model.DiscoveredFilterCategory
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.ScannedFileCandidate
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.model.ThemeMode
import com.example.ui.DeviceBrowserUiState
import com.example.ui.LargeFilesUiState
import com.example.ui.components.StoragePermissionCard
import com.example.ui.screens.DeviceBrowserScreen
import com.example.ui.screens.LargeFilesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StorageDashboardScreen
import com.example.ui.theme.PdPlayerTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceStorageDiscoveryRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var tempSharedRoot: File

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        tempSharedRoot = File(app.cacheDir, "test_shared_storage_${System.nanoTime()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        tempSharedRoot.deleteRecursively()
        DeviceStorageScanner(app, MediaStorage(app)).clearIndexCache()
        DevicePermissionHelper(app).resetTrackingForTests()
    }

    @Test
    fun permissionHelperTracksDeniedGrantedRevokedAndPromptDismissal() {
        var readGranted = false
        val helper = DevicePermissionHelper(
            context = app,
            overrideReadGranted = { readGranted },
            overrideWriteGranted = { readGranted }
        )
        helper.resetTrackingForTests()

        assertEquals(StoragePermissionStatus.DENIED, helper.currentStatus())
        assertFalse(helper.isPromptDismissed())

        helper.dismissPromptForSessionOrUser()
        assertTrue(helper.isPromptDismissed())

        // Granting permission transitions to GRANTED and resets prompt dismissal
        readGranted = true
        assertEquals(StoragePermissionStatus.GRANTED, helper.currentStatus())
        assertFalse(helper.isPromptDismissed())

        // Turning off permission transitions specifically to REVOKED instead of DENIED
        readGranted = false
        assertEquals(StoragePermissionStatus.REVOKED, helper.currentStatus())

        val manageIntent = helper.buildManageAllFilesIntent()
        val acceptableActions = setOf(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION,
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        )
        assertTrue(manageIntent.action in acceptableActions)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, helper.buildAppDetailsSettingsIntent().action)
    }

    @Test
    fun scannerDiscoversAllRequestedTypesSkipsRestrictedAndUpdatesIncrementally() = runBlocking {
        val downloads = File(tempSharedRoot, "Download").apply { mkdirs() }
        val movies = File(tempSharedRoot, "Movies").apply { mkdirs() }
        val pictures = File(tempSharedRoot, "Pictures").apply { mkdirs() }
        val music = File(tempSharedRoot, "Music").apply { mkdirs() }
        val androidData = File(tempSharedRoot, "Android/data/com.other.app").apply { mkdirs() }
        val androidObb = File(tempSharedRoot, "Android/obb/com.other.app").apply { mkdirs() }

        val expectedFiles = listOf(
            File(downloads, "manual.pdf").apply { writeBytes(ByteArray(2048)) },
            File(downloads, "proposal.docx").apply { writeBytes(ByteArray(1024)) },
            File(downloads, "metrics.xlsx").apply { writeBytes(ByteArray(1536)) },
            File(downloads, "budget.csv").apply { writeBytes(ByteArray(512)) },
            File(downloads, "slides.pptx").apply { writeBytes(ByteArray(3072)) },
            File(downloads, "notes.txt").apply { writeText("hello notes") },
            File(downloads, "bundle.zip").apply { writeBytes(ByteArray(4096)) },
            File(downloads, "release.apk").apply { writeBytes(ByteArray(8192)) },
            File(downloads, "blob.bin").apply { writeBytes(ByteArray(640)) },
            File(movies, "trailer.mp4").apply { writeBytes(ByteArray(16_384)) },
            File(pictures, "cover.jpg").apply { writeBytes(ByteArray(4_096)) },
            File(music, "theme.flac").apply { writeBytes(ByteArray(12_288)) }
        )
        // Restricted Android data/obb files that MUST be skipped
        File(androidData, "private.txt").writeText("restricted")
        File(androidObb, "main.obb").writeText("restricted")

        val scanner = DeviceStorageScanner(
            context = app,
            storage = MediaStorage(app),
            rootsProvider = { listOf(tempSharedRoot) }
        )
        scanner.clearIndexCache()

        val firstScan = scanner.scanAllAccessible()
        assertEquals(expectedFiles.size, firstScan.entries.size)
        assertFalse(firstScan.isIncremental)
        assertTrue(firstScan.skippedRestrictedCount >= 2)
        assertTrue(firstScan.entries.none { it.deviceFilePath?.contains("/Android/data") == true })
        assertTrue(firstScan.entries.none { it.deviceFilePath?.contains("/Android/obb") == true })

        val byName = firstScan.entries.associateBy { it.name }
        assertEquals(FileCategory.VIDEO, byName["trailer.mp4"]?.category)
        assertEquals(FileCategory.IMAGE, byName["cover.jpg"]?.category)
        assertEquals(FileCategory.AUDIO, byName["theme.flac"]?.category)
        assertEquals(FileCategory.DOCUMENT, byName["manual.pdf"]?.category)
        assertEquals(FileCategory.DOCUMENT, byName["proposal.docx"]?.category)
        assertEquals(FileCategory.DOCUMENT, byName["metrics.xlsx"]?.category)
        assertEquals(FileCategory.DOCUMENT, byName["slides.pptx"]?.category)
        assertEquals(FileCategory.DOCUMENT, byName["notes.txt"]?.category)
        assertEquals(FileCategory.ARCHIVE, byName["bundle.zip"]?.category)
        assertEquals(FileCategory.APK, byName["release.apk"]?.category)
        assertEquals(FileCategory.OTHER, byName["blob.bin"]?.category)

        assertTrue(FileTypeRegistry.matchesFilter(byName.getValue("manual.pdf"), DiscoveredFilterCategory.PDF))
        assertTrue(FileTypeRegistry.matchesFilter(byName.getValue("proposal.docx"), DiscoveredFilterCategory.WORD))
        assertTrue(FileTypeRegistry.matchesFilter(byName.getValue("metrics.xlsx"), DiscoveredFilterCategory.EXCEL))
        assertTrue(FileTypeRegistry.matchesFilter(byName.getValue("budget.csv"), DiscoveredFilterCategory.EXCEL))
        assertTrue(FileTypeRegistry.matchesFilter(byName.getValue("slides.pptx"), DiscoveredFilterCategory.POWERPOINT))
        assertTrue(FileTypeRegistry.matchesFilter(byName.getValue("notes.txt"), DiscoveredFilterCategory.TEXT))
        assertTrue(FileTypeRegistry.matchesFilter(byName.getValue("manual.pdf"), DiscoveredFilterCategory.DOWNLOADS))
        assertFalse(FileTypeRegistry.matchesFilter(byName.getValue("trailer.mp4"), DiscoveredFilterCategory.DOWNLOADS))

        // Unchanged incremental second scan reuses all cached entries
        val secondScan = scanner.scanAllAccessible()
        assertTrue(secondScan.isIncremental)
        assertEquals(expectedFiles.size, secondScan.reusedCount)
        assertEquals(0, secondScan.addedOrModifiedCount)
        assertEquals(0, secondScan.removedCount)

        // Add 1, delete 1, modify 1 -> incremental delta detects exact counts
        File(downloads, "added.md").writeText("# New")
        File(downloads, "blob.bin").delete()
        val notesFile = File(downloads, "notes.txt")
        notesFile.writeText("updated content that changes size")
        notesFile.setLastModified(System.currentTimeMillis() + 5_000L)

        val thirdScan = scanner.scanAllAccessible()
        assertEquals(expectedFiles.size, thirdScan.entries.size)
        assertEquals(2, thirdScan.addedOrModifiedCount)
        assertEquals(1, thirdScan.removedCount)
        assertNotNull(thirdScan.entries.find { it.name == "added.md" })
        assertTrue(thirdScan.entries.none { it.name == "blob.bin" })
    }

    @Test
    fun scannerPreservesCachedFilesWhenStorageRootIsTemporarilyUnavailableAndRemovesDeletedFilesAfterRecovery() = runBlocking {
        val original = File(tempSharedRoot, "source_voice.opus").apply {
            writeBytes(ByteArray(512) { it.toByte() })
        }
        // Duplicate configured roots must not make a complete scan look incomplete.
        val roots = mutableListOf(tempSharedRoot, tempSharedRoot)
        val scanner = DeviceStorageScanner(
            context = app,
            storage = MediaStorage(app),
            rootsProvider = { roots.toList() }
        )
        scanner.clearIndexCache()

        val initial = scanner.scanAllAccessible()
        assertEquals(1, initial.entries.size)
        assertEquals(0, initial.removedCount)

        // An unavailable storage root must not make valid cached media disappear.
        roots.clear()
        val unavailable = scanner.scanAllAccessible()
        assertEquals(1, unavailable.entries.size)
        assertEquals(0, unavailable.removedCount)
        assertEquals(original.canonicalPath, unavailable.entries.single().deviceFilePath)

        // Once storage is accessible again, a file deleted by its source app is removed.
        roots.add(tempSharedRoot)
        assertTrue(original.delete())
        val recovered = scanner.scanAllAccessible()
        assertTrue(recovered.entries.none { it.deviceFilePath == original.canonicalPath })
        assertEquals(1, recovered.removedCount)
    }

    @Test
    fun scannerScalesAcrossLargeDirectoryTreeAndHonorsCancellation() = runBlocking {
        for (folderIdx in 0 until 25) {
            val dir = File(tempSharedRoot, "Batch_$folderIdx").apply { mkdirs() }
            for (fileIdx in 0 until 50) {
                File(dir, "doc_${folderIdx}_$fileIdx.txt").writeText("entry")
            }
        }

        val scanner = DeviceStorageScanner(
            context = app,
            storage = MediaStorage(app),
            rootsProvider = { listOf(tempSharedRoot) }
        )
        scanner.clearIndexCache()

        val result = scanner.scanAllAccessible()
        assertEquals(1250, result.entries.size)
        assertTrue(result.scannedDirectories >= 26)

        // Verify cancellation
        var cancelledCallbackSeen = false
        try {
            scanner.scanAllAccessible(
                onProgress = { prog ->
                    if (prog.cancelled) {
                        cancelledCallbackSeen = true
                    }
                    if (prog.scannedDirectories >= 2) {
                        throw CancellationException("Stop scan")
                    }
                }
            )
        } catch (_: CancellationException) {
        }
        assertTrue(cancelledCallbackSeen)
    }

    @Test
    fun deviceFolderListingSortingAndMutationsWorkEndToEnd() = runBlocking {
        val alphaDir = File(tempSharedRoot, "Alpha").apply { mkdirs() }
        val betaDir = File(tempSharedRoot, "Beta").apply { mkdirs() }
        val pdfFile = File(tempSharedRoot, "a_doc.pdf").apply {
            writeBytes(ByteArray(300))
            setLastModified(1_000_000L)
        }
        val zipFile = File(tempSharedRoot, "z_pack.zip").apply {
            writeBytes(ByteArray(100))
            setLastModified(2_000_000L)
        }

        val scanner = DeviceStorageScanner(app, MediaStorage(app), rootsProvider = { listOf(tempSharedRoot) })

        val bySizeDesc = scanner.listDirectory(tempSharedRoot, SortField.SIZE, SortDirection.DESC)
        assertEquals(listOf("Alpha", "Beta", "a_doc.pdf", "z_pack.zip"), bySizeDesc.nodes.map { it.name })

        val byTypeAsc = scanner.listDirectory(tempSharedRoot, SortField.TYPE, SortDirection.ASC)
        val fileNodes = byTypeAsc.nodes.filterNot { it.isDirectory }
        assertEquals(listOf("z_pack.zip", "a_doc.pdf"), fileNodes.map { it.name }) // Archive < PDF alphabetically

        val createdFolder = scanner.createFolder(tempSharedRoot, "CreatedSub")
        assertTrue(createdFolder.exists() && createdFolder.isDirectory)

        val renamed = scanner.renameFileOrDir(pdfFile, "renamed_doc")
        assertEquals("renamed_doc.pdf", renamed.name)
        assertTrue(renamed.exists())
        assertFalse(pdfFile.exists())

        val copyRes = scanner.copyFiles(listOf(renamed), alphaDir)
        assertEquals(1, copyRes.succeededCount)
        assertTrue(File(alphaDir, "renamed_doc.pdf").exists())
        assertTrue(renamed.exists())

        // Self-move protection
        val selfMove = scanner.moveFiles(listOf(alphaDir), File(alphaDir, "Sub").apply { mkdirs() })
        assertEquals(0, selfMove.succeededCount)
        assertTrue(selfMove.errors.isNotEmpty())

        val moveRes = scanner.moveFiles(listOf(zipFile), betaDir)
        assertEquals(1, moveRes.succeededCount)
        assertFalse(zipFile.exists())
        assertTrue(File(betaDir, "z_pack.zip").exists())

        val deleteRes = scanner.deleteFiles(listOf(renamed, createdFolder))
        assertEquals(2, deleteRes.succeededCount)
        assertFalse(renamed.exists())
        assertFalse(createdFolder.exists())
    }

    @Test
    fun storageAnalyzerComputesDiscoveredMetricsAndGranularBreakdowns() = runBlocking {
        val downloads = File(tempSharedRoot, "Download").apply { mkdirs() }
        val f1 = File(downloads, "spec.pdf").apply { writeBytes(ByteArray(1024)) }
        val f2 = File(downloads, "deck.pptx").apply { writeBytes(ByteArray(2048)) }
        val f3 = File(tempSharedRoot, "clip.mp4").apply { writeBytes(ByteArray(4096)) }

        val entries = listOf(f1, f2, f3).map { f ->
            val info = FileTypeRegistry.classify(f.name)
            FileEntry(
                id = "dev_${f.name}",
                name = f.name,
                category = info.category,
                mimeType = info.mimeType,
                sizeBytes = f.length(),
                addedAt = f.lastModified(),
                createdAt = f.lastModified(),
                modifiedAt = f.lastModified(),
                deviceFilePath = f.canonicalPath,
                isInDownloads = f.parentFile?.name == "Download"
            )
        }

        val state = LibraryState(
            ready = true,
            items = emptyList(),
            discoveredFiles = entries,
            storagePermissionStatus = StoragePermissionStatus.GRANTED
        )

        val overview = StorageAnalyzer(app).analyze(state)
        assertEquals(3, overview.discoveredSharedCount)
        assertEquals(7168L, overview.discoveredSharedBytes)
        assertEquals("clip.mp4", overview.largestFiles.first().name)
        assertEquals(1 to 1024L, overview.granularCounts[DiscoveredFilterCategory.PDF])
        assertEquals(1 to 2048L, overview.granularCounts[DiscoveredFilterCategory.POWERPOINT])
        assertEquals(2 to 3072L, overview.granularCounts[DiscoveredFilterCategory.DOWNLOADS])
    }

    @Test
    fun repositoryLifecycleTransitionsDiscoveryFavoritesCopyAndDeleteForDeviceFiles() = runBlocking {
        val docs = File(tempSharedRoot, "Documents").apply { mkdirs() }
        val samplePdf = File(docs, "handbook.pdf").apply { writeBytes(ByteArray(1024)) }
        var granted = false
        val helper = DevicePermissionHelper(
            context = app,
            overrideReadGranted = { granted },
            overrideWriteGranted = { granted }
        )
        helper.resetTrackingForTests()
        val storage = MediaStorage(app)
        val scanner = DeviceStorageScanner(app, storage, rootsProvider = { listOf(tempSharedRoot) })
        val repo = LibraryRepository(
            context = app,
            permissionHelper = helper,
            storage = storage,
            deviceScanner = scanner
        )

        repo.initialize()
        assertEquals(StoragePermissionStatus.DENIED, repo.state.value.storagePermissionStatus)
        assertTrue(repo.state.value.discoveredFiles.isEmpty())

        // Grant permission and scan
        granted = true
        assertEquals(StoragePermissionStatus.GRANTED, repo.refreshStoragePermissionStatus())
        val scanOutput = repo.scanDeviceStorage(forceRefresh = true)
        assertNotNull(scanOutput)
        val discovered = repo.state.value.discoveredFiles.firstOrNull { it.name == "handbook.pdf" }
        assertNotNull(discovered)
        assertEquals(samplePdf.canonicalPath, discovered!!.deviceFilePath)

        // Toggle favorite on a discovered device file and verify it persists in state
        repo.toggleFavorite(discovered.id)
        assertTrue(repo.state.value.discoveredFiles.first { it.id == discovered.id }.favorite)

        // Revoking clears discovered entries cleanly
        granted = false
        assertEquals(StoragePermissionStatus.REVOKED, repo.refreshStoragePermissionStatus())
        assertTrue(repo.state.value.discoveredFiles.isEmpty())
    }

    @Test
    fun storagePermissionCardHandlesDeniedRevokedGrantedAndDismissStates() {
        var dismissed = false
        var requested = false
        var status by mutableStateOf(StoragePermissionStatus.REVOKED)

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                StoragePermissionCard(
                    status = status,
                    onRequestPermission = { requested = true },
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("All files access was revoked").assertIsDisplayed()
        composeRule.onNodeWithTag("storage_permission_grant_button").performClick()
        composeRule.onNodeWithTag("storage_permission_dismiss_button").performClick()
        assertTrue(requested)
        assertTrue(dismissed)

        composeRule.runOnUiThread { status = StoragePermissionStatus.GRANTED }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("storage_permission_card").assertCountEquals(0)
    }

    @Test
    fun deviceBrowserScreenDisplaysFoldersAndNavigates() {
        val docsDir = File(tempSharedRoot, "Documents").apply { mkdirs() }
        val sampleDoc = File(docsDir, "notes.pdf").apply { writeBytes(ByteArray(2048)) }
        val info = FileTypeRegistry.classify(sampleDoc.name)
        val entry = FileEntry(
            id = "dev_notes",
            name = sampleDoc.name,
            category = info.category,
            mimeType = info.mimeType,
            sizeBytes = sampleDoc.length(),
            modifiedAt = sampleDoc.lastModified(),
            addedAt = sampleDoc.lastModified(),
            deviceFilePath = sampleDoc.canonicalPath
        )

        val browserState = DeviceBrowserUiState(
            isOpen = true,
            availableRoots = listOf(tempSharedRoot),
            rootDir = tempSharedRoot,
            currentDir = tempSharedRoot,
            breadcrumbs = listOf(tempSharedRoot),
            nodes = listOf(
                DeviceDirectoryNode(
                    path = docsDir.canonicalPath,
                    name = "Documents",
                    isDirectory = true,
                    sizeBytes = 0L,
                    modifiedAt = docsDir.lastModified(),
                    childCount = 1
                ),
                DeviceDirectoryNode(
                    path = sampleDoc.canonicalPath,
                    name = sampleDoc.name,
                    isDirectory = false,
                    sizeBytes = sampleDoc.length(),
                    modifiedAt = sampleDoc.lastModified(),
                    entry = entry
                )
            )
        )

        var navigatedPath: String? = null
        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                DeviceBrowserScreen(
                    state = browserState,
                    permissionStatus = StoragePermissionStatus.GRANTED,
                    onRequestStoragePermission = {},
                    onNavigateInto = { navigatedPath = it },
                    onNavigateBreadcrumb = {},
                    onNavigateUp = {},
                    onSwitchRoot = {},
                    onRefresh = {},
                    onSetSort = { _, _ -> },
                    onLoadMore = {},
                    onCreateFolder = {},
                    onRenameNode = { _, _ -> },
                    onCopyPaths = { _, _ -> },
                    onMovePaths = { _, _ -> },
                    onDeletePaths = {},
                    onCopyToAppLibrary = {},
                    onOpenFile = {},
                    onToggleFavorite = {},
                    onShareFiles = {},
                    onComputeSha256 = { null },
                    loadThumbnail = { null },
                    listSubdirectories = { emptyList() },
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("device_folder_row_Documents").assertIsDisplayed().performClick()
        assertEquals(docsDir.canonicalPath, navigatedPath)
    }

    @Test
    fun settingsScreenExposesPermissionAndRescanButtons() {
        val docsDir = File(tempSharedRoot, "Documents").apply { mkdirs() }
        val sampleDoc = File(docsDir, "notes.pdf").apply { writeBytes(ByteArray(2048)) }
        val info = FileTypeRegistry.classify(sampleDoc.name)
        val entry = FileEntry(
            id = "dev_notes",
            name = sampleDoc.name,
            category = info.category,
            mimeType = info.mimeType,
            sizeBytes = sampleDoc.length(),
            modifiedAt = sampleDoc.lastModified(),
            addedAt = sampleDoc.lastModified(),
            deviceFilePath = sampleDoc.canonicalPath
        )

        val libState = LibraryState(
            ready = true,
            discoveredFiles = listOf(entry),
            storagePermissionStatus = StoragePermissionStatus.GRANTED
        )
        var rescanClicked = false
        var permClicked = false
        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                SettingsScreen(
                    state = libState,
                    onSetThemeMode = {},
                    onUpdatePreferences = {},
                    onClearCache = {},
                    onClearPlaybackHistory = {},
                    onSyncLinkedFolders = {},
                    onUnlinkFolder = {},
                    onLinkFolderClick = {},
                    onRequestStoragePermission = { permClicked = true },
                    onRefreshDeviceScan = { rescanClicked = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_storage_permission_button"))
        composeRule.onNodeWithTag("settings_storage_permission_button").performClick()
        composeRule.onNodeWithTag("settings_rescan_storage_button").performClick()
        assertTrue(permClicked)
        assertTrue(rescanClicked)
    }

    @Test
    fun storageDashboardShowsSharedStorageAndBrowseAction() {
        val docsDir = File(tempSharedRoot, "Documents").apply { mkdirs() }
        val sampleDoc = File(docsDir, "notes.pdf").apply { writeBytes(ByteArray(2048)) }
        val info = FileTypeRegistry.classify(sampleDoc.name)
        val entry = FileEntry(
            id = "dev_notes",
            name = sampleDoc.name,
            category = info.category,
            mimeType = info.mimeType,
            sizeBytes = sampleDoc.length(),
            modifiedAt = sampleDoc.lastModified(),
            addedAt = sampleDoc.lastModified(),
            deviceFilePath = sampleDoc.canonicalPath
        )

        val libState = LibraryState(
            ready = true,
            discoveredFiles = listOf(entry),
            storagePermissionStatus = StoragePermissionStatus.GRANTED
        )
        val overview = runBlocking { StorageAnalyzer(app).analyze(libState) }
        var openedBrowse = false
        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                StorageDashboardScreen(
                    overview = overview,
                    recycleBinCount = 0,
                    onRefresh = {},
                    onOpenLargeFiles = {},
                    onOpenDuplicates = {},
                    onOpenOldMedia = {},
                    onOpenRecycleBin = {},
                    onOpenInstalledApps = {},
                    onOpenCategory = {},
                    onBack = {},
                    permissionStatus = StoragePermissionStatus.GRANTED,
                    onOpenDeviceBrowser = { openedBrowse = true },
                    onOpenDiscoveredFilter = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_browse_device_button").assertIsDisplayed().performClick()
        assertTrue(openedBrowse)
    }

    @Test
    fun deviceScannerUsesDeterministicSha256Ids() {
        val scanner = DeviceStorageScanner(app, MediaStorage(app), rootsProvider = { listOf(tempSharedRoot) })
        val f = File(tempSharedRoot, "sample_clip.mp4").apply { writeBytes(ByteArray(128)) }
        val rec = com.example.model.DiscoveredFileRecord(
            canonicalPath = f.canonicalPath,
            name = f.name,
            sizeBytes = f.length(),
            modifiedAt = f.lastModified(),
            category = FileCategory.VIDEO,
            mimeType = "video/mp4",
            isInDownloads = false
        )
        val first = scanner.recordToEntry(rec, null)
        val second = scanner.recordToEntry(rec, null)
        assertEquals(first.id, second.id)
        assertTrue(first.id.startsWith("dev_"))
        assertEquals(36, first.id.length) // "dev_" + 32 hex chars
    }

    @Test
    fun largeFilesScreenAllowsDeletingDiscoveredDeviceFiles() {
        val devCandidate = ScannedFileCandidate(
            id = "dev_0123456789abcdef0123456789abcdef",
            name = "huge_backup.zip",
            category = FileCategory.ARCHIVE,
            mimeType = "application/zip",
            sizeBytes = 64L * 1024L * 1024L,
            modifiedAt = 1_700_000_000_000L,
            locationLabel = "/storage/emulated/0/Download",
            libraryFileId = null,
            localFilePath = "/storage/emulated/0/Download/huge_backup.zip",
            isReadOnlyExternal = false
        )
        var deletedIds: Set<String> = emptySet()
        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                LargeFilesScreen(
                    state = LargeFilesUiState(isScanning = false, results = listOf(devCandidate)),
                    libraryState = LibraryState(ready = true),
                    loadThumbnail = { null },
                    onScan = { _, _ -> },
                    onOpenCandidate = {},
                    onMoveSelected = { _, _ -> },
                    onDeleteSelected = { deletedIds = it },
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("huge_backup.zip").assertIsDisplayed()
        composeRule.onNodeWithTag("candidate_select_${devCandidate.id}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tool_delete_selected_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.waitForIdle()
        assertEquals(setOf(devCandidate.id), deletedIds)
    }

    @Test
    fun deviceBrowserScreenSupportsCompressZipAndPlaylistMenuActions() {
        val mediaFile = File(tempSharedRoot, "track.mp3").apply { writeBytes(ByteArray(2048)) }
        val info = FileTypeRegistry.classify(mediaFile.name)
        val entry = FileEntry(
            id = "dev_track",
            name = mediaFile.name,
            category = info.category,
            mimeType = info.mimeType,
            sizeBytes = mediaFile.length(),
            modifiedAt = mediaFile.lastModified(),
            addedAt = mediaFile.lastModified(),
            deviceFilePath = mediaFile.canonicalPath
        )
        val browserState = DeviceBrowserUiState(
            isOpen = true,
            availableRoots = listOf(tempSharedRoot),
            rootDir = tempSharedRoot,
            currentDir = tempSharedRoot,
            breadcrumbs = listOf(tempSharedRoot),
            nodes = listOf(
                DeviceDirectoryNode(
                    path = mediaFile.canonicalPath,
                    name = mediaFile.name,
                    isDirectory = false,
                    sizeBytes = mediaFile.length(),
                    modifiedAt = mediaFile.lastModified(),
                    entry = entry
                )
            )
        )
        var playlistRequestedFor: FileEntry? = null
        var zipRequestedName: String? = null
        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                DeviceBrowserScreen(
                    state = browserState,
                    permissionStatus = StoragePermissionStatus.GRANTED,
                    onRequestStoragePermission = {},
                    onNavigateInto = {},
                    onNavigateBreadcrumb = {},
                    onNavigateUp = {},
                    onSwitchRoot = {},
                    onRefresh = {},
                    onSetSort = { _, _ -> },
                    onLoadMore = {},
                    onCreateFolder = {},
                    onRenameNode = { _, _ -> },
                    onCopyPaths = { _, _ -> },
                    onMovePaths = { _, _ -> },
                    onDeletePaths = {},
                    onCopyToAppLibrary = {},
                    onOpenFile = {},
                    onToggleFavorite = {},
                    onShareFiles = {},
                    onComputeSha256 = { null },
                    loadThumbnail = { null },
                    listSubdirectories = { emptyList() },
                    onClose = {},
                    onCompressZip = { _, name -> zipRequestedName = name },
                    onAddToPlaylist = { playlistRequestedFor = it }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("file_menu_button_${entry.id}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Add to playlist").performClick()
        composeRule.waitForIdle()
        assertEquals(entry.id, playlistRequestedFor?.id)

        composeRule.onNodeWithTag("file_menu_button_${entry.id}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Compress to ZIP").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()
        assertEquals("track.zip", zipRequestedName)
    }

    @Test
    fun concurrentDeviceScanDoesNotClobberFavoriteMutations() = runBlocking {
        val docsDir = File(tempSharedRoot, "Documents").apply { mkdirs() }
        repeat(40) { idx ->
            File(docsDir, "doc_$idx.txt").writeText("hello $idx")
        }
        val helper = DevicePermissionHelper(
            context = app,
            overrideReadGranted = { true },
            overrideWriteGranted = { true }
        )
        helper.resetTrackingForTests()
        val storage = MediaStorage(app)
        val scanner = DeviceStorageScanner(app, storage, rootsProvider = { listOf(tempSharedRoot) })
        val repo = LibraryRepository(
            context = app,
            permissionHelper = helper,
            storage = storage,
            deviceScanner = scanner
        )
        repo.initialize()

        // Seed an app library file to toggle favorite concurrently during a background scan
        val appMedia = File(tempSharedRoot, "song.mp3").apply { writeBytes(ByteArray(1024) { 7 }) }
        repo.importUris(listOf(android.net.Uri.fromFile(appMedia)), com.example.model.ROOT_FOLDER_ID)
        val itemId = repo.state.value.items.first().id

        val scanDeferred = async(Dispatchers.Default) {
            repo.scanDeviceStorage(forceRefresh = true)
        }
        val mutateDeferred = async(Dispatchers.Default) {
            delay(5L)
            repo.toggleFavorite(itemId)
        }
        awaitAll(scanDeferred, mutateDeferred)

        val finalState = repo.state.value
        assertTrue(finalState.files.first { it.id == itemId }.favorite)
        assertTrue(finalState.discoveredFiles.size >= 40)
        assertFalse(finalState.deviceScanProgress.isScanning)
    }    
    @Test
    fun recursiveCopyRejectsSymbolicLinksWithoutLeavingPartialDestination() = runBlocking {
        val sourceDir = File(tempSharedRoot, "source_with_link").apply { mkdirs() }
        File(sourceDir, "readable.txt").writeText("preserve this source file")
        val externalDir = File(tempSharedRoot, "outside_source").apply { mkdirs() }
        File(externalDir, "outside.txt").writeText("must not be traversed")
        val link = File(sourceDir, "linked_folder")
        try {
            Files.createSymbolicLink(link.toPath(), externalDir.toPath())
        } catch (error: Exception) {
            org.junit.Assume.assumeNoException(error)
        }

        val destination = File(tempSharedRoot, "destination").apply { mkdirs() }
        val scanner = DeviceStorageScanner(
            context = app,
            storage = MediaStorage(app),
            rootsProvider = { listOf(tempSharedRoot) }
        )

        val result = scanner.copyFiles(listOf(sourceDir), destination)

        assertEquals(0, result.succeededCount)
        assertTrue(result.errors.isNotEmpty())
        assertTrue(sourceDir.exists())
        assertTrue(File(sourceDir, "readable.txt").readText() == "preserve this source file")
        assertFalse(File(destination, "source_with_link").exists())

        val rootLink = File(tempSharedRoot, "source_root_link")
        try {
            Files.createSymbolicLink(rootLink.toPath(), externalDir.toPath())
        } catch (error: Exception) {
            org.junit.Assume.assumeNoException(error)
        }
        val rootLinkResult = scanner.copyFiles(listOf(rootLink), destination)
        assertEquals(0, rootLinkResult.succeededCount)
        assertTrue(rootLinkResult.errors.isNotEmpty())
        assertFalse(File(destination, "source_root_link").exists())
        assertTrue(File(externalDir, "outside.txt").exists())
    }

}
