package com.example.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import com.example.model.CategoryBreakdown
import com.example.model.DeviceStorageIndexStats
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.StorageOverview
import com.example.model.StorageVolumeSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class StorageAnalyzer(private val context: Context) {

    suspend fun analyze(
        libraryState: LibraryState,
        deviceStats: DeviceStorageIndexStats? = null,
        recentDeviceFiles: List<FileEntry> = emptyList(),
        largestDeviceFiles: List<FileEntry> = emptyList(),
        hasAllFilesPermission: Boolean = libraryState.permissionStatus.isGranted
    ): StorageOverview = withContext(Dispatchers.IO) {
        val dataPath = Environment.getDataDirectory()
        val statFs = StatFs(dataPath.path)
        val deviceTotal = statFs.totalBytes.coerceAtLeast(0L)
        val deviceAvail = statFs.availableBytes.coerceAtLeast(0L)
        val deviceUsed = (deviceTotal - deviceAvail).coerceAtLeast(0L)

        val volumes = queryStorageVolumes()

        val totalsByCategory = FileCategory.entries.associateWith { 0L }.toMutableMap()
        val countsByCategory = FileCategory.entries.associateWith { 0 }.toMutableMap()
        var appPrivateBytes = 0L
        var linkedAccessibleBytes = 0L

        for (file in libraryState.files) {
            totalsByCategory[file.category] = (totalsByCategory[file.category] ?: 0L) + file.sizeBytes
            countsByCategory[file.category] = (countsByCategory[file.category] ?: 0) + 1
            if (file.isLinkedExternal) {
                linkedAccessibleBytes += file.sizeBytes
            } else {
                appPrivateBytes += file.sizeBytes
            }
        }

        if (deviceStats != null) {
            for ((cat, countAndBytes) in deviceStats.categoryTotals) {
                countsByCategory[cat] = (countsByCategory[cat] ?: 0) + countAndBytes.first
                totalsByCategory[cat] = (totalsByCategory[cat] ?: 0L) + countAndBytes.second
            }
        }

        val recycleBinBytes = libraryState.recycleBin.sumOf { it.entry.sizeBytes }
        val unreadableLinked = libraryState.linkedFolders.count { it.permissionLost }

        val breakdown = FileCategory.entries.map { cat ->
            CategoryBreakdown(
                category = cat,
                fileCount = countsByCategory[cat] ?: 0,
                totalBytes = totalsByCategory[cat] ?: 0L
            )
        }.sortedByDescending { it.totalBytes }

        val combinedRecent = (recentDeviceFiles + libraryState.files)
            .distinctBy { it.externalPath ?: it.id }
            .sortedByDescending { it.modifiedAt.takeIf { m -> m > 0L } ?: it.addedAt }
            .take(10)

        val combinedLargest = (largestDeviceFiles + libraryState.files)
            .distinctBy { it.externalPath ?: it.id }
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
            scannedFileCount = libraryState.files.size + (deviceStats?.totalFiles ?: 0),
            linkedUnreadableCount = unreadableLinked,
            deviceIndexedFiles = deviceStats?.totalFiles ?: 0,
            deviceIndexedBytes = deviceStats?.totalBytes ?: 0L,
            downloadsCount = deviceStats?.downloadsCount ?: 0,
            downloadsBytes = deviceStats?.downloadsBytes ?: 0L,
            documentSubtypes = deviceStats?.documentSubtypes ?: emptyList(),
            recentFiles = combinedRecent,
            largestFiles = combinedLargest,
            hasAllFilesPermission = hasAllFilesPermission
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
