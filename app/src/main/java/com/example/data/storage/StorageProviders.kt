package com.example.data.storage

import android.content.Context
import android.os.StatFs
import com.example.model.CategoryStats
import com.example.model.DeviceStorageInfo
import com.example.model.FileCategory
import com.example.model.MediaItem

enum class StorageProviderKind {
    PRIVATE_LIBRARY,
    SAF_EXTERNAL,
    CLOUD_FUTURE
}

data class StorageProviderDescriptor(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: StorageProviderKind,
    val isConnected: Boolean,
    val isAvailableInBuild: Boolean,
    val itemCount: Int = 0
)

/**
 * Extensible provider boundary for local private storage, Android SAF trees,
 * and future cloud storage integrations (no cloud providers implemented in Phase 1).
 */
interface StorageProvider {
    val id: String
    val displayName: String
    val kind: StorageProviderKind
    suspend fun inspectStatus(): StorageProviderDescriptor
}

interface CloudStorageProvider : StorageProvider {
    val supportsSync: Boolean
    suspend fun isAuthenticated(): Boolean
}

class LocalLibraryStorageProvider(
    private val itemCountProvider: () -> Int,
    private val privateBytesProvider: () -> Long
) : StorageProvider {
    override val id: String = "local-private"
    override val displayName: String = "Internal App Library"
    override val kind: StorageProviderKind = StorageProviderKind.PRIVATE_LIBRARY

    override suspend fun inspectStatus(): StorageProviderDescriptor {
        val count = itemCountProvider()
        return StorageProviderDescriptor(
            id = id,
            title = displayName,
            subtitle = "$count private items stored on device",
            kind = kind,
            isConnected = true,
            isAvailableInBuild = true,
            itemCount = count
        )
    }
}

class SafExternalStorageProvider(
    private val linkedCountProvider: () -> Int,
    private val externalItemCountProvider: () -> Int
) : StorageProvider {
    override val id: String = "saf-external"
    override val displayName: String = "Linked Device Folders (SAF)"
    override val kind: StorageProviderKind = StorageProviderKind.SAF_EXTERNAL

    override suspend fun inspectStatus(): StorageProviderDescriptor {
        val folders = linkedCountProvider()
        val items = externalItemCountProvider()
        return StorageProviderDescriptor(
            id = id,
            title = displayName,
            subtitle = if (folders == 0) {
                "No external folders linked yet"
            } else {
                "$folders linked ${if (folders == 1) "folder" else "folders"} · $items items"
            },
            kind = kind,
            isConnected = folders > 0,
            isAvailableInBuild = true,
            itemCount = items
        )
    }
}

class DeviceStorageAnalyzer(private val context: Context) {

    fun inspect(activeItems: List<MediaItem>, trashedItems: List<MediaItem>, privateBytes: Long): DeviceStorageInfo {
        val stat = StatFs(context.filesDir.absolutePath)
        val total = stat.totalBytes.coerceAtLeast(0L)
        val available = stat.availableBytes.coerceAtLeast(0L)
        val used = (total - available).coerceAtLeast(0L)

        val grouped = activeItems.groupBy { it.category }
        val breakdown = FileCategory.entries.map { cat ->
            val list = grouped[cat].orEmpty()
            CategoryStats(
                category = cat,
                count = list.size,
                totalBytes = list.sumOf { it.sizeBytes }
            )
        }
        val trashBytes = trashedItems.filter { !it.isLinkedExternal }.sumOf { it.sizeBytes }

        return DeviceStorageInfo(
            totalBytes = total,
            usedBytes = used,
            availableBytes = available,
            libraryPrivateBytes = privateBytes,
            trashBytes = trashBytes,
            categoryStats = breakdown
        )
    }
}
