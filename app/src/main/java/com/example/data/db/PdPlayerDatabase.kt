package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        FileEntity::class,
        FolderEntity::class,
        FileMetadataEntity::class,
        PlaylistEntity::class,
        PlaylistItemEntity::class,
        FilePermissionEntity::class,
        UserPreferenceEntity::class,
        StorageScanHistoryEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class PdPlayerDatabase : RoomDatabase() {
    abstract fun fileDao(): FileDao
    abstract fun folderDao(): FolderDao
    abstract fun fileMetadataDao(): FileMetadataDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun permissionDao(): PermissionDao
    abstract fun preferenceDao(): PreferenceDao
    abstract fun scanHistoryDao(): StorageScanHistoryDao

    companion object {
        const val DB_NAME = "pd_player.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE files ADD COLUMN category TEXT NOT NULL DEFAULT 'OTHER'")
                db.execSQL("ALTER TABLE files ADD COLUMN mimeType TEXT")
                db.execSQL("ALTER TABLE files ADD COLUMN thumbnailPath TEXT")
                db.execSQL("ALTER TABLE files ADD COLUMN isTrashed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE files ADD COLUMN trashedAt INTEGER")
                db.execSQL("ALTER TABLE files ADD COLUMN originalFolderId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_files_category ON files(category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_files_isTrashed ON files(isTrashed)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS storage_scan_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        scannedAt INTEGER NOT NULL,
                        sourceLabel TEXT NOT NULL,
                        filesFound INTEGER NOT NULL,
                        totalBytes INTEGER NOT NULL,
                        status TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var instance: PdPlayerDatabase? = null

        fun getInstance(context: Context): PdPlayerDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PdPlayerDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
