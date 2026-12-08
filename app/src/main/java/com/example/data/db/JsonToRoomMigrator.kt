package com.example.data.db

import android.content.Context
import com.example.model.PersistedLibraryPayload
import com.example.model.ROOT_FOLDER_ID
import com.example.model.fileCategoryForName
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Safely migrates any legacy JSON library metadata (`pd_player_library_v1.json`)
 * into Room SQLite without losing existing imported files, folders, or playlists.
 */
object JsonToRoomMigrator {

    private const val LEGACY_JSON_FILE = "pd_player_library_v1.json"
    private const val PREFS_NAME = "pd_player_prefs"
    private const val PREF_THEME = "pd_player_theme_mode"
    private const val MIGRATED_PREF_KEY = "migrated_from_json_v1"

    private val json = Json {
        ignoreUnknownKeys = true
    }

    suspend fun migrateIfNeeded(context: Context, db: PdPlayerDatabase) {
        val prefDao = db.preferenceDao()
        if (prefDao.get(MIGRATED_PREF_KEY)?.prefValue == "true") return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val legacyTheme = prefs.getString(PREF_THEME, null)
        if (!legacyTheme.isNullOrBlank() && prefDao.get("theme_mode") == null) {
            prefDao.put(UserPreferenceEntity("theme_mode", legacyTheme, System.currentTimeMillis()))
        }

        // Ensure root folder exists
        val existingFolders = db.folderDao().getAllOnce()
        if (existingFolders.none { it.id == ROOT_FOLDER_ID }) {
            db.folderDao().upsert(
                FolderEntity(
                    id = ROOT_FOLDER_ID,
                    name = "Library",
                    parentId = null,
                    createdAt = System.currentTimeMillis()
                )
            )
        }

        val legacyFile = File(context.filesDir, LEGACY_JSON_FILE)
        if (legacyFile.exists()) {
            try {
                val payload = json.decodeFromString<PersistedLibraryPayload>(legacyFile.readText())
                val folderEntities = payload.folders
                    .filter { it.id != ROOT_FOLDER_ID }
                    .map {
                        FolderEntity(
                            id = it.id,
                            name = it.name,
                            parentId = it.parentId ?: ROOT_FOLDER_ID,
                            createdAt = it.createdAt.takeIf { c -> c > 0L } ?: System.currentTimeMillis()
                        )
                    }
                if (folderEntities.isNotEmpty()) {
                    db.folderDao().upsertAll(folderEntities)
                }

                val fileEntities = payload.items.map { item ->
                    FileEntity(
                        id = item.id,
                        name = item.name,
                        storedName = item.storedName,
                        kind = item.kind?.name,
                        category = fileCategoryForName(item.name).name,
                        mimeType = item.mimeType,
                        sizeBytes = item.sizeBytes,
                        durationMs = item.durationMs,
                        folderId = item.folderId.ifBlank { ROOT_FOLDER_ID },
                        favorite = item.favorite,
                        lastPlayedAt = item.lastPlayedAt,
                        resumeMs = item.resumeMs,
                        addedAt = item.addedAt,
                        externalUri = item.externalUri,
                        sourceTreeUri = item.sourceTreeUri,
                        contentHash = item.contentHash,
                        thumbnailPath = item.thumbnailPath,
                        isTrashed = item.isTrashed,
                        trashedAt = item.trashedAt,
                        originalFolderId = item.originalFolderId
                    )
                }
                if (fileEntities.isNotEmpty()) {
                    db.fileDao().upsertAll(fileEntities)
                }

                val validIds = fileEntities.map { it.id }.toHashSet()
                for (pl in payload.playlists) {
                    db.playlistDao().createPlaylistWithItems(
                        PlaylistEntity(id = pl.id, name = pl.name, createdAt = pl.createdAt),
                        pl.itemIds.filter { it in validIds }
                    )
                }

                for (lf in payload.linkedFolders) {
                    db.permissionDao().upsert(
                        FilePermissionEntity(
                            treeUri = lf.uri,
                            displayName = lf.displayName,
                            folderId = lf.folderId,
                            addedAt = lf.addedAt,
                            lastSyncedAt = lf.lastSyncedAt,
                            permissionLost = lf.permissionLost
                        )
                    )
                }
            } catch (_: Exception) {
                // Keep legacy JSON intact if parsing fails
            }
        }

        prefDao.put(UserPreferenceEntity(MIGRATED_PREF_KEY, "true", System.currentTimeMillis()))
    }
}
