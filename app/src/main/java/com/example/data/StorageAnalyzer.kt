package com.example.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import com.example.model.CategoryBreakdown
import com.example.model.FileCategory
import com.example.model.StorageOverview
import com.example.model.StorageVolumeSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class StorageAnalyzer(private val context: Context) {

    suspend fun analyze(libraryState: LibraryState): StorageOverview = withContext(Dispatchers.IO) {
        val dataPath = Environment.getDataDirectory()
        val statFs = StatFs(dataPath.path)
        val deviceTotal = statFs.totalBytes.coerceAtLeast(0L)
        val deviceAvail = statFs.availableBytes.coerceAtLeast(0L)
        val deviceUsed = (deviceTotal - deviceAvail).coerceAtLeast(0L)

        val volumes = queryStorageVolumes()

        val totalsByCategory = com.example.model.FileCategory.entries.associateWith { 0L }.toMutableMap()
        val countsByCategory = com.example.model.FileCategory.entries.associateWith { 0 }.toMutableMap()
        val granularTotals = com.example.model.DiscoveredFilterCategory.entries.associateWith { 0L }.toMutableMap()
        val granularCountsMap = com.example.model.DiscoveredFilterCategory.entries.associateWith { 0 }.toMutableMap()

        var appPrivateBytes = 0L
        var linkedAccessibleBytes = 0L
        var discoveredSharedBytes = 0L
        var discoveredSharedCount = 0

        val now = System.currentTimeMillis()
        val recentCutoff = now - com.example.model.FileTypeRegistry.SEVEN_DAYS_MS
        val allCandidates = mutableListOf<com.example.model.ScannedFileCandidate>()
        val seenPaths = HashSet<String>()

        fun processEntry(file: com.example.model.FileEntry, locationLabel: String) {
            totalsByCategory[file.category] = (totalsByCategory[file.category] ?: 0L) + file.sizeBytes
            countsByCategory[file.category] = (countsByCategory[file.category] ?: 0) + 1

            for (filter in com.example.model.DiscoveredFilterCategory.entries) {
                if (filter == com.example.model.DiscoveredFilterCategory.ALL) continue
                if (com.example.model.FileTypeRegistry.matchesFilter(file, filter, recentCutoffMs = recentCutoff)) {
                    granularCountsMap[filter] = (granularCountsMap[filter] ?: 0) + 1
                    granularTotals[filter] = (granularTotals[filter] ?: 0L) + file.sizeBytes
                }
            }

            allCandidates.add(
                com.example.model.ScannedFileCandidate(
                    id = file.id,
                    name = file.name,
                    category = file.category,
                    mimeType = file.mimeType,
                    sizeBytes = file.sizeBytes,
                    modifiedAt = file.modifiedAt.takeIf { it > 0L } ?: file.addedAt,
                    locationLabel = locationLabel,
                    libraryFileId = if (!file.isDeviceFile) file.id else null,
                    localFilePath = file.deviceFilePath,
                    externalUriString = file.externalUri,
                    isReadOnlyExternal = file.isLinkedExternal
                )
            )
        }

        for (file in libraryState.files) {
            file.deviceFilePath?.let { seenPaths.add(it) }
            if (file.isLinkedExternal) {
                linkedAccessibleBytes += file.sizeBytes
                processEntry(file, "Linked SAF")
            } else {
                appPrivateBytes += file.sizeBytes
                processEntry(file, "App Library")
            }
        }

        for (file in libraryState.discoveredFiles) {
            val p = file.deviceFilePath
            if (p != null && !seenPaths.add(p)) continue
            discoveredSharedBytes += file.sizeBytes
            discoveredSharedCount++
            processEntry(file, p?.substringBeforeLast('/') ?: "Shared storage")
        }

        val recycleBinBytes = libraryState.recycleBin.sumOf { it.entry.sizeBytes }
        val unreadableLinked = libraryState.linkedFolders.count { it.permissionLost }
        val totalScanned = libraryState.files.size + discoveredSharedCount

        val breakdown = com.example.model.FileCategory.entries.map { cat ->
            CategoryBreakdown(
                category = cat,
                fileCount = countsByCategory[cat] ?: 0,
                totalBytes = totalsByCategory[cat] ?: 0L
            )
        }.sortedByDescending { it.totalBytes }

        val granularSummary = com.example.model.DiscoveredFilterCategory.entries
            .filter { it != com.example.model.DiscoveredFilterCategory.ALL }
            .associateWith { filter ->
                (granularCountsMap[filter] ?: 0) to (granularTotals[filter] ?: 0L)
            }

        val recentTop = allCandidates
            .filter { it.modifiedAt > 0L }
            .sortedByDescending { it.modifiedAt }
            .take(10)

        val largestTop = allCandidates
            .filter { it.sizeBytes > 0L }
            .sortedByDescending { it.sizeBytes }
            .take(10)

        StorageOverview(
            deviceTotalBytes = deviceTotal,
            deviceAvailableBytes = deviceAvail,
            deviceUsedBytes = deviceUsed,
            appPrivateBytes = appPrivateBytes,
            linkedAccessibleBytes = linkedAccessibleBytes,
            recycleBinBytes = recycleBinBytes,
            categories = breakdown,
            volumes = volumes,
            scannedFileCount = totalScanned,
            linkedUnreadableCount = unreadableLinked,
            discoveredSharedBytes = discoveredSharedBytes,
            discoveredSharedCount = discoveredSharedCount,
            restrictedAreasCount = libraryState.deviceScanProgress.skippedRestrictedCount,
            recentFiles = recentTop,
            largestFiles = largestTop,
            granularCounts = granularSummary
        )
    }

    fun queryStorageVolumes(): List<StorageVolumeSummary> {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
        return sm.storageVolumes.mapIndexed { index, vol ->
            val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                vol.directory
            } else if (vol.isPrimary) {
                Environment.getExternalStorageDirectory()
            } else {
                null
            }
            var totalBytes: Long? = null
            var availBytes: Long? = null
            if (dir != null && dir.exists()) {
                try {
                    val sf = StatFs(dir.path)
                    totalBytes = sf.totalBytes
                    availBytes = sf.availableBytes
                } catch (_: Exception) {
                }
            }
            val id = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                vol.uuid ?: if (vol.isPrimary) "primary" else "vol_$index"
            } else {
                @Suppress("DEPRECATION")
                vol.uuid ?: if (vol.isPrimary) "primary" else "vol_$index"
            }
            StorageVolumeSummary(
                id = id,
                description = vol.getDescription(context)?.takeIf { it.isNotBlank() }
                    ?: if (vol.isPrimary) "Internal storage" else "External volume",
                isPrimary = vol.isPrimary,
                isRemovable = vol.isRemovable,
                state = vol.state,
                totalBytes = totalBytes,
                availableBytes = availBytes,
                mountPath = dir?.absolutePath
            )
        }
    }
}
