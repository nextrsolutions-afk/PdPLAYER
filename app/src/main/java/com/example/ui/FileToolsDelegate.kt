package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import com.example.data.ArchivePreviewData
import com.example.data.DocumentHelper
import com.example.data.LibraryRepository
import com.example.model.ApkInspectionInfo
import com.example.model.ArchiveConflictStrategy
import com.example.model.ArchiveEntryItem
import com.example.model.ArchiveProgress
import com.example.model.DeviceDirectoryNode
import com.example.model.DuplicateGroup
import com.example.model.DuplicateScanProgress
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.InstalledAppInfo
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SafDocumentNode
import com.example.model.ScannedFileCandidate
import com.example.model.SortDirection
import com.example.model.SortField
import com.example.model.StorageOverview
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class ActiveFileViewer {
    data class Pdf(val entry: FileEntry, val uri: Uri) : ActiveFileViewer()
    data class Text(val entry: FileEntry, val uri: Uri, val isRtf: Boolean) : ActiveFileViewer()
    data class Image(val entry: FileEntry, val uri: Uri) : ActiveFileViewer()
    data class Archive(val entry: FileEntry?, val uri: Uri, val title: String) : ActiveFileViewer()
    data class Apk(val entry: FileEntry, val info: ApkInspectionInfo?) : ActiveFileViewer()
    data class ExternalFallback(val entry: FileEntry, val uri: Uri?) : ActiveFileViewer()
}

data class SafBreadcrumb(
    val uri: Uri,
    val label: String
)

data class SafBrowserUiState(
    val treeUri: Uri? = null,
    val breadcrumbs: List<SafBreadcrumb> = emptyList(),
    val nodes: List<SafDocumentNode> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class DeviceBrowserUiState(
    val isOpen: Boolean = false,
    val availableRoots: List<File> = emptyList(),
    val rootDir: File? = null,
    val currentDir: File? = null,
    val breadcrumbs: List<File> = emptyList(),
    val nodes: List<DeviceDirectoryNode> = emptyList(),
    val isRestricted: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
    val sortField: SortField = SortField.NAME,
    val sortDirection: SortDirection = SortDirection.ASC,
    val visibleLimit: Int = 150
)

data class LargeFilesUiState(
    val isScanning: Boolean = false,
    val minSizeBytes: Long = 10L * 1024L * 1024L,
    val categoryFilter: FileCategory? = null,
    val results: List<ScannedFileCandidate> = emptyList()
)

data class DuplicatesUiState(
    val progress: DuplicateScanProgress = DuplicateScanProgress(),
    val groups: List<DuplicateGroup> = emptyList(),
    val hasScanned: Boolean = false
)

data class OldMediaUiState(
    val isLoading: Boolean = false,
    val minAgeDays: Int = 90,
    val results: List<ScannedFileCandidate> = emptyList()
)

data class ArchiveUiState(
    val entries: List<ArchiveEntryItem> = emptyList(),
    val isLoading: Boolean = false,
    val progress: ArchiveProgress = ArchiveProgress(),
    val error: String? = null,
    val preview: ArchivePreviewData? = null
)

data class InstalledAppsUiState(
    val isLoading: Boolean = false,
    val apps: List<InstalledAppInfo> = emptyList(),
    val hasUsageStatsAccess: Boolean = false
)

class FileToolsDelegate(
    private val application: Application,
    private val repository: LibraryRepository,
    private val scope: CoroutineScope,
    private val showToast: (String) -> Unit
) {
    private val _storageOverview = MutableStateFlow<StorageOverview?>(null)
    val storageOverview: StateFlow<StorageOverview?> = _storageOverview.asStateFlow()

    private val _largeFiles = MutableStateFlow(LargeFilesUiState())
    val largeFiles: StateFlow<LargeFilesUiState> = _largeFiles.asStateFlow()

    private val _duplicates = MutableStateFlow(DuplicatesUiState())
    val duplicates: StateFlow<DuplicatesUiState> = _duplicates.asStateFlow()

    private val _oldMedia = MutableStateFlow(OldMediaUiState())
    val oldMedia: StateFlow<OldMediaUiState> = _oldMedia.asStateFlow()

    private val _archive = MutableStateFlow(ArchiveUiState())
    val archive: StateFlow<ArchiveUiState> = _archive.asStateFlow()

    private val _installedApps = MutableStateFlow(InstalledAppsUiState())
    val installedApps: StateFlow<InstalledAppsUiState> = _installedApps.asStateFlow()

    private val _safBrowser = MutableStateFlow(SafBrowserUiState())
    val safBrowser: StateFlow<SafBrowserUiState> = _safBrowser.asStateFlow()

    private val _deviceBrowser = MutableStateFlow(DeviceBrowserUiState())
    val deviceBrowser: StateFlow<DeviceBrowserUiState> = _deviceBrowser.asStateFlow()

    private val _activeViewer = MutableStateFlow<ActiveFileViewer?>(null)
    val activeViewer: StateFlow<ActiveFileViewer?> = _activeViewer.asStateFlow()

    private var duplicateJob: Job? = null
    private var archiveJob: Job? = null
    private var deviceBrowserJob: Job? = null

    fun refreshStorageOverview() {
        scope.launch {
            try {
                val snap = repository.state.value
                val (stats, recentDev, largestDev) = withContext(Dispatchers.IO) {
                    if (snap.permissionStatus.isGranted) {
                        Triple(
                            repository.deviceIndex.queryStats(),
                            repository.deviceIndex.queryTopRecent(10),
                            repository.deviceIndex.queryTopLargest(10)
                        )
                    } else {
                        Triple(null, emptyList(), emptyList())
                    }
                }
                _storageOverview.value = repository.storageAnalyzer.analyze(
                    libraryState = snap,
                    deviceStats = stats,
                    recentDeviceFiles = recentDev,
                    largestDeviceFiles = largestDev,
                    hasAllFilesPermission = snap.permissionStatus.isGranted
                )
            } catch (e: Exception) {
                showToast("Could not analyze storage: ${e.message ?: "Error"}")
            }
        }
    }

    fun scanLargeFiles(minSizeBytes: Long = _largeFiles.value.minSizeBytes, category: FileCategory? = _largeFiles.value.categoryFilter) {
        scope.launch {
            _largeFiles.value = _largeFiles.value.copy(
                isScanning = true,
                minSizeBytes = minSizeBytes,
                categoryFilter = category
            )
            val filtered = withContext(Dispatchers.IO) {
                repository.collectScanCandidates()
                    .filter { it.sizeBytes >= minSizeBytes }
                    .filter { category == null || it.category == category }
                    .sortedByDescending { it.sizeBytes }
            }
            _largeFiles.value = _largeFiles.value.copy(isScanning = false, results = filtered)
        }
    }

    fun startDuplicateScan() {
        duplicateJob?.cancel()
        duplicateJob = scope.launch {
            val candidates = withContext(Dispatchers.IO) { repository.collectScanCandidates() }
            try {
                val output = repository.duplicateDetector.scanForDuplicates(
                    candidates = candidates,
                    existingHashCache = repository.state.value.hashCache,
                    onProgress = { progress ->
                        _duplicates.value = _duplicates.value.copy(progress = progress)
                    }
                )
                repository.saveDuplicateScanOutput(output)
                _duplicates.value = DuplicatesUiState(
                    progress = DuplicateScanProgress(isScanning = false, phaseLabel = "Complete"),
                    groups = output.groups,
                    hasScanned = true
                )
            } catch (_: CancellationException) {
                _duplicates.value = _duplicates.value.copy(
                    progress = DuplicateScanProgress(isScanning = false, phaseLabel = "Cancelled")
                )
                showToast("Duplicate scan cancelled.")
            } catch (e: Exception) {
                _duplicates.value = _duplicates.value.copy(
                    progress = DuplicateScanProgress(isScanning = false, phaseLabel = "Error")
                )
                showToast("Duplicate scan failed: ${e.message ?: "Error"}")
            }
        }
    }

    fun cancelDuplicateScan() {
        duplicateJob?.cancel()
        duplicateJob = null
    }

    fun removeDeletedIdsFromScanResults(deletedIds: Set<String>) {
        _largeFiles.value = _largeFiles.value.copy(
            results = _largeFiles.value.results.filterNot { it.libraryFileId in deletedIds }
        )
        _oldMedia.value = _oldMedia.value.copy(
            results = _oldMedia.value.results.filterNot { it.libraryFileId in deletedIds }
        )
        _duplicates.value = _duplicates.value.copy(
            groups = _duplicates.value.groups.mapNotNull { group ->
                val remaining = group.files.filterNot { it.libraryFileId in deletedIds }
                if (remaining.size >= 2) group.copy(files = remaining) else null
            }
        )
    }

    fun scanOldMedia(minAgeDays: Int = _oldMedia.value.minAgeDays) {
        scope.launch {
            _oldMedia.value = _oldMedia.value.copy(isLoading = true, minAgeDays = minAgeDays)
            val cutoffMs = if (minAgeDays <= 0) Long.MAX_VALUE else System.currentTimeMillis() - minAgeDays * 86_400_000L
            val results = withContext(Dispatchers.IO) {
                repository.collectScanCandidates()
                    .filter {
                        it.category == FileCategory.VIDEO ||
                            it.category == FileCategory.AUDIO ||
                            it.category == FileCategory.IMAGE
                    }
                    .filter { it.modifiedAt in 1L..cutoffMs }
                    .sortedBy { it.modifiedAt }
            }
            _oldMedia.value = _oldMedia.value.copy(isLoading = false, results = results)
        }
    }

    fun loadInstalledApps() {
        scope.launch {
            _installedApps.value = _installedApps.value.copy(isLoading = true)
            try {
                val res = repository.installedAppsRepo.loadLaunchableApps()
                _installedApps.value = InstalledAppsUiState(
                    isLoading = false,
                    apps = res.apps,
                    hasUsageStatsAccess = res.hasUsageStatsAccess
                )
            } catch (e: Exception) {
                _installedApps.value = _installedApps.value.copy(isLoading = false)
                showToast("Could not load installed apps: ${e.message ?: "Error"}")
            }
        }
    }

    fun openViewer(viewer: ActiveFileViewer?) {
        _activeViewer.value = viewer
        if (viewer is ActiveFileViewer.Archive) {
            loadArchiveEntries(viewer.uri)
        }
    }

    fun closeViewer() {
        _activeViewer.value = null
        _archive.value = ArchiveUiState()
    }

    fun loadArchiveEntries(uri: Uri) {
        archiveJob?.cancel()
        archiveJob = scope.launch {
            _archive.value = ArchiveUiState(isLoading = true)
            try {
                val entries = repository.archiveManager.listZipEntries(uri)
                _archive.value = ArchiveUiState(entries = entries, isLoading = false)
            } catch (_: CancellationException) {
                _archive.value = ArchiveUiState(isLoading = false, error = "Listing cancelled.")
            } catch (e: Exception) {
                _archive.value = ArchiveUiState(
                    isLoading = false,
                    error = e.message ?: "Could not open ZIP archive."
                )
            }
        }
    }

    fun previewZipEntry(uri: Uri, entryPath: String) {
        scope.launch {
            try {
                val data = repository.archiveManager.previewEntryBytes(uri, entryPath)
                _archive.value = _archive.value.copy(preview = data, error = null)
            } catch (e: Exception) {
                showToast(e.message ?: "Cannot preview archive entry.")
            }
        }
    }

    fun dismissZipPreview() {
        _archive.value = _archive.value.copy(preview = null)
    }

    fun extractArchiveToLibrary(
        uri: Uri,
        targetFolderId: String,
        strategy: ArchiveConflictStrategy
    ) {
        archiveJob?.cancel()
        archiveJob = scope.launch {
            try {
                val summary = repository.extractArchiveIntoLibrary(
                    archiveUri = uri,
                    targetFolderId = targetFolderId,
                    conflictStrategy = strategy,
                    onProgress = { prog ->
                        _archive.value = _archive.value.copy(progress = prog)
                    }
                )
                _archive.value = _archive.value.copy(progress = ArchiveProgress(isRunning = false))
                showToast("Extracted ${summary.importedCount} files into library.")
            } catch (_: CancellationException) {
                _archive.value = _archive.value.copy(progress = ArchiveProgress(isRunning = false))
                showToast("Extraction cancelled.")
            } catch (e: Exception) {
                _archive.value = _archive.value.copy(progress = ArchiveProgress(isRunning = false))
                showToast(e.message ?: "Extraction failed.")
            }
        }
    }

    fun createZipInLibrary(entryIds: Set<String>, zipName: String, targetFolderId: String = ROOT_FOLDER_ID) {
        archiveJob?.cancel()
        archiveJob = scope.launch {
            try {
                val created = repository.createZipFromEntries(
                    entryIds = entryIds,
                    archiveName = zipName,
                    targetFolderId = targetFolderId,
                    onProgress = { prog ->
                        _archive.value = _archive.value.copy(progress = prog)
                    }
                )
                _archive.value = _archive.value.copy(progress = ArchiveProgress(isRunning = false))
                showToast("Created ${created.name}")
            } catch (_: CancellationException) {
                _archive.value = _archive.value.copy(progress = ArchiveProgress(isRunning = false))
                showToast("Compression cancelled.")
            } catch (e: Exception) {
                _archive.value = _archive.value.copy(progress = ArchiveProgress(isRunning = false))
                showToast(e.message ?: "Could not create ZIP archive.")
            }
        }
    }

    fun cancelArchiveJob() {
        archiveJob?.cancel()
        archiveJob = null
        _archive.value = _archive.value.copy(progress = ArchiveProgress(isRunning = false), isLoading = false)
    }

    fun openSafFolder(treeUri: Uri, label: String) {
        scope.launch {
            _safBrowser.value = SafBrowserUiState(
                treeUri = treeUri,
                breadcrumbs = listOf(SafBreadcrumb(treeUri, label)),
                isLoading = true
            )
            loadSafNodes(treeUri, treeUri)
        }
    }

    fun navigateSafInto(node: SafDocumentNode) {
        val treeUri = _safBrowser.value.treeUri ?: return
        val nextUri = Uri.parse(node.uriString)
        val updatedCrumbs = _safBrowser.value.breadcrumbs + SafBreadcrumb(nextUri, node.name)
        _safBrowser.value = _safBrowser.value.copy(breadcrumbs = updatedCrumbs, isLoading = true, error = null)
        scope.launch { loadSafNodes(treeUri, nextUri) }
    }

    fun navigateSafToBreadcrumb(index: Int) {
        val treeUri = _safBrowser.value.treeUri ?: return
        val crumbs = _safBrowser.value.breadcrumbs
        if (index !in crumbs.indices) return
        val trimmed = crumbs.take(index + 1)
        _safBrowser.value = _safBrowser.value.copy(breadcrumbs = trimmed, isLoading = true, error = null)
        scope.launch { loadSafNodes(treeUri, trimmed.last().uri) }
    }

    fun refreshCurrentSafDirectory() {
        val treeUri = _safBrowser.value.treeUri ?: return
        val currentUri = _safBrowser.value.breadcrumbs.lastOrNull()?.uri ?: treeUri
        _safBrowser.value = _safBrowser.value.copy(isLoading = true, error = null)
        scope.launch { loadSafNodes(treeUri, currentUri) }
    }

    fun closeSafBrowser() {
        _safBrowser.value = SafBrowserUiState()
    }

    fun createSafSubfolder(name: String) {
        val treeUri = _safBrowser.value.treeUri ?: return
        val parentUri = _safBrowser.value.breadcrumbs.lastOrNull()?.uri ?: treeUri
        scope.launch {
            try {
                repository.createSafSubfolder(parentUri, treeUri, name)
                loadSafNodes(treeUri, parentUri)
                showToast("Folder created.")
            } catch (e: Exception) {
                showToast(e.message ?: "Could not create folder.")
            }
        }
    }

    fun renameSafNode(node: SafDocumentNode, newName: String) {
        val treeUri = _safBrowser.value.treeUri ?: return
        val currentDir = _safBrowser.value.breadcrumbs.lastOrNull()?.uri ?: treeUri
        scope.launch {
            try {
                repository.renameSafDocument(Uri.parse(node.uriString), newName)
                loadSafNodes(treeUri, currentDir)
                showToast("Renamed to $newName")
            } catch (e: Exception) {
                showToast(e.message ?: "Rename failed.")
            }
        }
    }

    fun deleteSafNode(node: SafDocumentNode) {
        val treeUri = _safBrowser.value.treeUri ?: return
        val currentDir = _safBrowser.value.breadcrumbs.lastOrNull()?.uri ?: treeUri
        scope.launch {
            try {
                repository.deleteSafDocument(Uri.parse(node.uriString))
                loadSafNodes(treeUri, currentDir)
                showToast("Deleted ${node.name}")
            } catch (e: Exception) {
                showToast(e.message ?: "Delete failed.")
            }
        }
    }

    private suspend fun loadSafNodes(treeUri: Uri, dirUri: Uri) {
        try {
            val nodes = repository.listSafDirectory(treeUri, dirUri)
            _safBrowser.value = _safBrowser.value.copy(nodes = nodes, isLoading = false, error = null)
        } catch (e: Exception) {
            _safBrowser.value = _safBrowser.value.copy(
                nodes = emptyList(),
                isLoading = false,
                error = e.message ?: "Folder access error."
            )
        }
    }

    fun openDeviceBrowser(initialDir: File? = null) {
        deviceBrowserJob?.cancel()
        deviceBrowserJob = scope.launch {
            val roots = withContext(Dispatchers.IO) { repository.deviceScanner.accessibleRoots() }
            val chosenRoot = roots.firstOrNull()
            val target = initialDir ?: chosenRoot
            if (chosenRoot == null || target == null) {
                _deviceBrowser.value = DeviceBrowserUiState(
                    isOpen = true,
                    availableRoots = roots,
                    rootDir = null,
                    currentDir = null,
                    isLoading = false,
                    error = "No readable shared storage folder is currently accessible."
                )
                return@launch
            }
            val crumbs = buildBreadcrumbs(chosenRoot, target)
            _deviceBrowser.value = _deviceBrowser.value.copy(
                isOpen = true,
                availableRoots = roots,
                rootDir = chosenRoot,
                currentDir = target,
                breadcrumbs = crumbs,
                isLoading = true,
                error = null,
                visibleLimit = 150
            )
            loadDeviceDirectory(target)
        }
    }

    fun switchDeviceRoot(root: File) {
        deviceBrowserJob?.cancel()
        deviceBrowserJob = scope.launch {
            _deviceBrowser.value = _deviceBrowser.value.copy(
                isOpen = true,
                rootDir = root,
                currentDir = root,
                breadcrumbs = listOf(root),
                isLoading = true,
                error = null,
                visibleLimit = 150
            )
            loadDeviceDirectory(root)
        }
    }

    fun navigateDeviceInto(dirPath: String) {
        val target = File(dirPath)
        val root = _deviceBrowser.value.rootDir ?: target
        val crumbs = buildBreadcrumbs(root, target)
        _deviceBrowser.value = _deviceBrowser.value.copy(
            currentDir = target,
            breadcrumbs = crumbs,
            isLoading = true,
            error = null,
            visibleLimit = 150
        )
        deviceBrowserJob?.cancel()
        deviceBrowserJob = scope.launch { loadDeviceDirectory(target) }
    }

    fun navigateDeviceBreadcrumb(index: Int) {
        val crumbs = _deviceBrowser.value.breadcrumbs
        if (index !in crumbs.indices) return
        val target = crumbs[index]
        val trimmed = crumbs.take(index + 1)
        _deviceBrowser.value = _deviceBrowser.value.copy(
            currentDir = target,
            breadcrumbs = trimmed,
            isLoading = true,
            error = null,
            visibleLimit = 150
        )
        deviceBrowserJob?.cancel()
        deviceBrowserJob = scope.launch { loadDeviceDirectory(target) }
    }

    fun navigateDeviceUp(): Boolean {
        val crumbs = _deviceBrowser.value.breadcrumbs
        if (crumbs.size > 1) {
            navigateDeviceBreadcrumb(crumbs.lastIndex - 1)
            return true
        }
        closeDeviceBrowser()
        return false
    }

    fun refreshCurrentDeviceDirectory() {
        val cur = _deviceBrowser.value.currentDir ?: return
        _deviceBrowser.value = _deviceBrowser.value.copy(isLoading = true, error = null)
        deviceBrowserJob?.cancel()
        deviceBrowserJob = scope.launch { loadDeviceDirectory(cur) }
    }

    fun setDeviceBrowserSort(field: SortField, direction: SortDirection) {
        _deviceBrowser.value = _deviceBrowser.value.copy(
            sortField = field,
            sortDirection = direction,
            isLoading = true
        )
        val cur = _deviceBrowser.value.currentDir ?: return
        deviceBrowserJob?.cancel()
        deviceBrowserJob = scope.launch { loadDeviceDirectory(cur) }
    }

    fun loadMoreDeviceBrowserItems() {
        _deviceBrowser.value = _deviceBrowser.value.copy(
            visibleLimit = _deviceBrowser.value.visibleLimit + 150
        )
    }

    fun closeDeviceBrowser() {
        deviceBrowserJob?.cancel()
        deviceBrowserJob = null
        _deviceBrowser.value = DeviceBrowserUiState()
    }

    fun createDeviceFolder(name: String) {
        val parent = _deviceBrowser.value.currentDir ?: return
        scope.launch {
            try {
                repository.deviceScanner.createFolder(parent, name)
                loadDeviceDirectory(parent)
                showToast("Folder created.")
            } catch (e: Exception) {
                showToast(e.message ?: "Could not create folder.")
            }
        }
    }

    fun renameDeviceNode(path: String, newName: String) {
        val cur = _deviceBrowser.value.currentDir ?: return
        scope.launch {
            try {
                val renamed = repository.deviceScanner.renameFileOrDir(File(path), newName)
                loadDeviceDirectory(cur)
                repository.syncDiscoveredAfterDeviceMutation(renamedPair = path to renamed)
                showToast("Renamed to ${renamed.name}")
            } catch (e: Exception) {
                showToast(e.message ?: "Rename failed.")
            }
        }
    }

    fun copyDevicePaths(paths: List<String>, destDirPath: String) {
        val cur = _deviceBrowser.value.currentDir ?: return
        scope.launch {
            val res = repository.deviceScanner.copyFiles(paths.map(::File), File(destDirPath))
            loadDeviceDirectory(cur)
            if (res.succeededCount > 0) {
                repository.scanDeviceStorage(forceRefresh = false)
            }
            val msg = buildString {
                append("Copied ${res.succeededCount} ${if (res.succeededCount == 1) "item" else "items"}.")
                if (res.errors.isNotEmpty()) append(" ${res.errors.first()}")
            }
            showToast(msg)
        }
    }

    fun moveDevicePaths(paths: List<String>, destDirPath: String) {
        val cur = _deviceBrowser.value.currentDir ?: return
        scope.launch {
            val res = repository.deviceScanner.moveFiles(paths.map(::File), File(destDirPath))
            loadDeviceDirectory(cur)
            val removed = paths.filterNot { File(it).exists() }.toSet()
            if (res.succeededCount > 0 || removed.isNotEmpty()) {
                repository.syncDiscoveredAfterDeviceMutation(removedPaths = removed)
            }
            val msg = buildString {
                append("Moved ${res.succeededCount} ${if (res.succeededCount == 1) "item" else "items"}.")
                if (res.errors.isNotEmpty()) append(" ${res.errors.first()}")
            }
            showToast(msg)
        }
    }

    fun deleteDevicePaths(paths: List<String>) {
        val cur = _deviceBrowser.value.currentDir ?: return
        scope.launch {
            val targets = paths.map(::File)
            val res = repository.deviceScanner.deleteFiles(targets)
            loadDeviceDirectory(cur)
            val actuallyDeleted = paths.filterNot { File(it).exists() }.toSet()
            if (actuallyDeleted.isNotEmpty()) {
                repository.syncDiscoveredAfterDeviceMutation(removedPaths = actuallyDeleted)
            }
            val msg = buildString {
                append("Deleted ${res.succeededCount} ${if (res.succeededCount == 1) "item" else "items"}.")
                if (res.errors.isNotEmpty()) append(" ${res.errors.first()}")
            }
            showToast(msg)
        }
    }

    suspend fun listSubdirectoriesForPicker(dir: File): List<File> = withContext(Dispatchers.IO) {
        try {
            val canonical = dir.canonicalPath
            if (repository.storage.isSystemRestrictedPath(canonical) || !dir.canRead()) {
                return@withContext emptyList()
            }
            dir.listFiles()
                ?.filter { child ->
                    child.isDirectory && child.canRead() && !repository.storage.isSystemRestrictedPath(child.canonicalPath)
                }
                ?.sortedBy { it.name.lowercase(Locale.ROOT) }
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun loadDeviceDirectory(dir: File) {
        val cur = _deviceBrowser.value
        val listing = repository.deviceScanner.listDirectory(
            dir = dir,
            sortField = cur.sortField,
            sortDirection = cur.sortDirection,
            userStates = repository.state.value.deviceFileStates
        )
        _deviceBrowser.value = _deviceBrowser.value.copy(
            currentDir = listing.directory,
            nodes = listing.nodes,
            isRestricted = listing.isRestricted,
            isLoading = false,
            error = listing.errorMessage
        )
    }

    private fun buildBreadcrumbs(root: File, target: File): List<File> {
        val rootPath = try { root.canonicalPath } catch (_: Exception) { root.path }
        val targetPath = try { target.canonicalPath } catch (_: Exception) { target.path }
        if (!targetPath.startsWith(rootPath)) {
            return listOf(target)
        }
        val list = mutableListOf(File(rootPath))
        if (targetPath == rootPath) return list
        val rel = targetPath.removePrefix(rootPath).trimStart(File.separatorChar)
        var acc = File(rootPath)
        rel.split(File.separatorChar).filter { it.isNotBlank() }.forEach { seg ->
            acc = File(acc, seg)
            list.add(acc)
        }
        return list
    }

    suspend fun loadThumbnail(entry: FileEntry): Bitmap? {
        val uri = repository.resolveFileUri(entry) ?: return null
        return repository.thumbnailLoader.loadThumbnail(
            key = "${entry.id}_${entry.modifiedAt}",
            uri = uri,
            category = entry.category,
            mimeType = entry.mimeType
        )
    }

    suspend fun loadCandidateThumbnail(candidate: ScannedFileCandidate): Bitmap? {
        val uri = when {
            !candidate.localFilePath.isNullOrBlank() -> Uri.fromFile(java.io.File(candidate.localFilePath))
            !candidate.externalUriString.isNullOrBlank() -> Uri.parse(candidate.externalUriString)
            else -> return null
        }
        return repository.thumbnailLoader.loadThumbnail(
            key = "${candidate.id}_${candidate.modifiedAt}",
            uri = uri,
            category = candidate.category,
            mimeType = candidate.mimeType
        )
    }

    fun buildExternalOpenIntent(entry: FileEntry): android.content.Intent? {
        val contentUri = repository.storage.shareableContentUri(entry) ?: return null
        return if (DocumentHelper.canOpenExternal(application, contentUri, entry.mimeType)) {
            DocumentHelper.buildExternalViewIntent(contentUri, entry.mimeType)
        } else {
            null
        }
    }

    fun buildShareIntent(entries: List<FileEntry>): android.content.Intent? {
        return DocumentHelper.buildShareIntent(application, repository.storage, entries)
    }
}
