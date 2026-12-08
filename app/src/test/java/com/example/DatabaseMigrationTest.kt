package com.example

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.PdPlayerDatabase
import com.example.data.db.StorageScanHistoryEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseMigrationTest {

    @Test
    fun migrationFrom1To2PreservesFilesFoldersAndAddsV2ColumnsAndScanHistory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dbName = "migration_test.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // Create authentic Room v1 schema and seed user data before migration
        val v1Db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        v1Db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS folders (
                id TEXT NOT NULL PRIMARY KEY,
                name TEXT NOT NULL,
                parentId TEXT,
                createdAt INTEGER NOT NULL
            )
            """.trimIndent()
        )
        v1Db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS files (
                id TEXT NOT NULL PRIMARY KEY,
                name TEXT NOT NULL,
                storedName TEXT NOT NULL,
                kind TEXT,
                sizeBytes INTEGER NOT NULL,
                durationMs INTEGER NOT NULL,
                folderId TEXT NOT NULL,
                favorite INTEGER NOT NULL,
                lastPlayedAt INTEGER,
                resumeMs INTEGER NOT NULL,
                addedAt INTEGER NOT NULL,
                externalUri TEXT,
                sourceTreeUri TEXT,
                contentHash TEXT
            )
            """.trimIndent()
        )
        v1Db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS file_metadata (
                fileId TEXT NOT NULL PRIMARY KEY,
                width INTEGER NOT NULL,
                height INTEGER NOT NULL,
                bitrate INTEGER NOT NULL,
                sampleRate INTEGER NOT NULL,
                channelCount INTEGER NOT NULL,
                codec TEXT,
                updatedAt INTEGER NOT NULL,
                FOREIGN KEY(fileId) REFERENCES files(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        v1Db.execSQL("CREATE TABLE IF NOT EXISTS playlists (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, createdAt INTEGER NOT NULL)")
        v1Db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS playlist_items (
                playlistId TEXT NOT NULL,
                fileId TEXT NOT NULL,
                sortOrder INTEGER NOT NULL,
                PRIMARY KEY(playlistId, fileId),
                FOREIGN KEY(playlistId) REFERENCES playlists(id) ON DELETE CASCADE,
                FOREIGN KEY(fileId) REFERENCES files(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        v1Db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS file_access_permissions (
                treeUri TEXT NOT NULL PRIMARY KEY,
                displayName TEXT NOT NULL,
                folderId TEXT NOT NULL,
                addedAt INTEGER NOT NULL,
                lastSyncedAt INTEGER,
                permissionLost INTEGER NOT NULL
            )
            """.trimIndent()
        )
        v1Db.execSQL("CREATE TABLE IF NOT EXISTS user_preferences (prefKey TEXT NOT NULL PRIMARY KEY, prefValue TEXT NOT NULL, updatedAt INTEGER NOT NULL)")

        v1Db.execSQL("CREATE INDEX IF NOT EXISTS index_files_folderId ON files(folderId)")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS index_files_favorite ON files(favorite)")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS index_files_lastPlayedAt ON files(lastPlayedAt)")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS index_files_contentHash ON files(contentHash)")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS index_folders_parentId ON folders(parentId)")
        v1Db.execSQL("CREATE INDEX IF NOT EXISTS index_playlist_items_fileId ON playlist_items(fileId)")

        v1Db.execSQL("INSERT INTO folders (id, name, parentId, createdAt) VALUES ('library-root', 'Library', NULL, 1000)")
        v1Db.execSQL(
            """
            INSERT INTO files (id, name, storedName, kind, sizeBytes, durationMs, folderId, favorite, lastPlayedAt, resumeMs, addedAt, externalUri, sourceTreeUri, contentHash)
            VALUES ('f1', 'concert.mp4', 'f1.mp4', 'VIDEO', 8192, 60000, 'library-root', 1, 5000, 1200, 1000, NULL, NULL, 'abc123')
            """.trimIndent()
        )
        v1Db.version = 1
        v1Db.close()

        val migratedDb = Room.databaseBuilder(context, PdPlayerDatabase::class.java, dbName)
            .addMigrations(PdPlayerDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            val active = migratedDb.fileDao().getAllActiveOnce()
            assertEquals(1, active.size)
            assertEquals("concert.mp4", active.first().name)
            assertEquals("OTHER", active.first().category)
            assertFalse(active.first().isTrashed)

            migratedDb.scanHistoryDao().insert(
                StorageScanHistoryEntity(
                    scannedAt = 9999L,
                    sourceLabel = "Post-migration verification",
                    filesFound = 1,
                    totalBytes = 8192L,
                    status = "Verified"
                )
            )
            assertEquals("Post-migration verification", migratedDb.scanHistoryDao().observeRecentScans().first().firstOrNull()?.sourceLabel)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }
}
