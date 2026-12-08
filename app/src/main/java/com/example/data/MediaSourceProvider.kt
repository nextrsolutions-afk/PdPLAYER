package com.example.data

import android.net.Uri
import com.example.model.MediaItem

/**
 * Extensible abstraction for media sources.
 * Local app-private files, discovered device shared storage files, and SAF external trees
 * implement this contract today; future remote providers can register additional providers
 * without changing the library database or player engine.
 */
enum class MediaSourceType {
    LOCAL_PRIVATE,
    DEVICE_SHARED_STORAGE,
    ANDROID_SAF_TREE
}

interface MediaSourceProvider {
    val sourceType: MediaSourceType
    val displayName: String
    fun owns(item: MediaItem): Boolean
    fun resolveUri(item: MediaItem): Uri?
}

class LocalMediaSourceProvider(
    private val storage: MediaStorage
) : MediaSourceProvider {
    override val sourceType: MediaSourceType = MediaSourceType.LOCAL_PRIVATE
    override val displayName: String = "App private library"

    override fun owns(item: MediaItem): Boolean = !item.isLinkedExternal && !item.isDeviceFile

    override fun resolveUri(item: MediaItem): Uri? {
        if (item.isLinkedExternal || item.isDeviceFile) return null
        return storage.uriForItem(item)
    }
}

class DeviceMediaSourceProvider(
    private val storage: MediaStorage
) : MediaSourceProvider {
    override val sourceType: MediaSourceType = MediaSourceType.DEVICE_SHARED_STORAGE
    override val displayName: String = "Device shared storage"

    override fun owns(item: MediaItem): Boolean = !item.isLinkedExternal && item.isDeviceFile

    override fun resolveUri(item: MediaItem): Uri? {
        if (item.isLinkedExternal || !item.isDeviceFile) return null
        return storage.uriForItem(item)
    }
}

class SafMediaSourceProvider(
    private val storage: MediaStorage
) : MediaSourceProvider {
    override val sourceType: MediaSourceType = MediaSourceType.ANDROID_SAF_TREE
    override val displayName: String = "External folders (SAF)"

    override fun owns(item: MediaItem): Boolean = item.isLinkedExternal

    override fun resolveUri(item: MediaItem): Uri? {
        if (!item.isLinkedExternal) return null
        return storage.uriForItem(item)
    }
}
