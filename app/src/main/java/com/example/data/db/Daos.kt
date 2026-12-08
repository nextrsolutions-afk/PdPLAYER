package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FileDao {
    @Query("SELECT * FROM files WHERE isTrashed = 0 ORDER BY LOWER(name) ASC")
    fun observeActiveFiles(): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 1 ORDER BY trashedAt DESC")
    fun observeTrashedFiles(): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND category = :category ORDER BY LOWER(name) ASC LIMIT :limit OFFSET :offset")
    suspend fun getByCategoryPaged(category: String, limit: Int, offset: Int): List<FileEntity>

    @Query("SELECT * FROM files WHERE isTrashed = 0")
    suspend fun getAllActiveOnce(): List<FileEntity>

    @Query("SELECT * FROM files WHERE isTrashed = 1")
    suspend fun getAllTrashedOnce(): List<FileEntity>

    @Query("SELECT * FROM files WHERE id = :id")
    suspend fun getById(id: String): FileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FileEntity)

    @Query("UPDATE files SET favorite = NOT favorite WHERE id = :id")
    suspend fun toggleFavorite(id: String)

    @Query("UPDATE files SET lastPlayedAt = :playedAt, durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END WHERE id = :id")
    suspend fun recordOpened(id: String, playedAt: Long, durationMs: Long)

    @Query("UPDATE files SET resumeMs = :resumeMs WHERE id = :id")
    suspend fun updateResumePosition(id: String, resumeMs: Long)

    @Query("UPDATE files SET name = :newName WHERE id = :id")
    suspend fun rename(id: String, newName: String)

    @Query("UPDATE files SET folderId = :folderId WHERE id IN (:ids)")
    suspend fun moveToFolder(ids: List<String>, folderId: String)

    @Query("UPDATE files SET folderId = :newParentId WHERE folderId = :oldFolderId AND isTrashed = 0")
    suspend fun reparentFolderFiles(oldFolderId: String, newParentId: String)

    @Query("UPDATE files SET isTrashed = 1, trashedAt = :trashedAt, originalFolderId = folderId WHERE id IN (:ids)")
    suspend fun moveToTrash(ids: List<String>, trashedAt: Long)

    @Query("UPDATE files SET isTrashed = 0, trashedAt = NULL, folderId = COALESCE(originalFolderId, :fallbackFolderId) WHERE id IN (:ids)")
    suspend fun restoreFromTrash(ids: List<String>, fallbackFolderId: String)

    @Query("DELETE FROM files WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM files WHERE sourceTreeUri = :treeUri")
    suspend fun deleteBySourceTree(treeUri: String)
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY LOWER(name) ASC")
    fun observeFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    suspend fun getAllOnce(): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: FolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(folders: List<FolderEntity>)

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface FileMetadataDao {
    @Query("SELECT * FROM file_metadata WHERE fileId = :fileId")
    suspend fun getForFile(fileId: String): FileMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: FileMetadataEntity)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_items ORDER BY sortOrder ASC")
    fun observePlaylistItems(): Flow<List<PlaylistItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: PlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylistItems(items: List<PlaylistItemEntity>)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun maxSortOrder(playlistId: String): Int

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND fileId = :fileId")
    suspend fun removeItem(playlistId: String, fileId: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Transaction
    suspend fun createPlaylistWithItems(playlist: PlaylistEntity, fileIds: List<String>) {
        upsertPlaylist(playlist)
        if (fileIds.isNotEmpty()) {
            upsertPlaylistItems(
                fileIds.distinct().mapIndexed { index, fileId ->
                    PlaylistItemEntity(playlistId = playlist.id, fileId = fileId, sortOrder = index)
                }
            )
        }
    }
}

@Dao
interface PermissionDao {
    @Query("SELECT * FROM file_access_permissions ORDER BY addedAt DESC")
    fun observePermissions(): Flow<List<FilePermissionEntity>>

    @Query("SELECT * FROM file_access_permissions")
    suspend fun getAllOnce(): List<FilePermissionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(permission: FilePermissionEntity)

    @Query("UPDATE file_access_permissions SET permissionLost = :lost WHERE treeUri = :treeUri")
    suspend fun setPermissionLost(treeUri: String, lost: Boolean)

    @Query("DELETE FROM file_access_permissions WHERE treeUri = :treeUri")
    suspend fun delete(treeUri: String)
}

@Dao
interface PreferenceDao {
    @Query("SELECT * FROM user_preferences WHERE prefKey = :key")
    suspend fun get(key: String): UserPreferenceEntity?

    @Query("SELECT prefValue FROM user_preferences WHERE prefKey = :key")
    fun observeValue(key: String): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(pref: UserPreferenceEntity)
}

@Dao
interface StorageScanHistoryDao {
    @Query("SELECT * FROM storage_scan_history ORDER BY scannedAt DESC LIMIT 20")
    fun observeRecentScans(): Flow<List<StorageScanHistoryEntity>>

    @Insert
    suspend fun insert(scan: StorageScanHistoryEntity)
}
