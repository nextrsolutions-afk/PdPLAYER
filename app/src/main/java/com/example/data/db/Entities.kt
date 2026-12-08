package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "files",
    indices = [
        Index(value = ["folderId"]),
        Index(value = ["category"]),
        Index(value = ["favorite"]),
        Index(value = ["lastPlayedAt"]),
        Index(value = ["isTrashed"]),
        Index(value = ["contentHash"])
    ]
)
data class FileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val storedName: String,
    val kind: String?,
    val category: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val durationMs: Long,
    val folderId: String,
    val favorite: Boolean,
    val lastPlayedAt: Long?,
    val resumeMs: Long,
    val addedAt: Long,
    val externalUri: String?,
    val sourceTreeUri: String?,
    val contentHash: String?,
    val thumbnailPath: String?,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val originalFolderId: String? = null
)

@Entity(
    tableName = "folders",
    indices = [Index(value = ["parentId"])]
)
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val parentId: String?,
    val createdAt: Long
)

@Entity(
    tableName = "file_metadata",
    foreignKeys = [
        ForeignKey(
            entity = FileEntity::class,
            parentColumns = ["id"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class FileMetadataEntity(
    @PrimaryKey val fileId: String,
    val width: Int = 0,
    val height: Int = 0,
    val bitrate: Int = 0,
    val sampleRate: Int = 0,
    val channelCount: Int = 0,
    val codec: String? = null,
    val updatedAt: Long = 0L
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long
)

@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "fileId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = FileEntity::class,
            parentColumns = ["id"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["fileId"])]
)
data class PlaylistItemEntity(
    val playlistId: String,
    val fileId: String,
    val sortOrder: Int
)

@Entity(tableName = "file_access_permissions")
data class FilePermissionEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val folderId: String,
    val addedAt: Long,
    val lastSyncedAt: Long?,
    val permissionLost: Boolean
)

@Entity(tableName = "user_preferences")
data class UserPreferenceEntity(
    @PrimaryKey val prefKey: String,
    val prefValue: String,
    val updatedAt: Long
)

@Entity(tableName = "storage_scan_history")
data class StorageScanHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val scannedAt: Long,
    val sourceLabel: String,
    val filesFound: Int,
    val totalBytes: Long,
    val status: String
)
