package com.example.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.model.CategoryBreakdown
import com.example.model.DeviceCollectionFilter
import com.example.model.DeviceStorageIndexStats
import com.example.model.DocumentSubType
import com.example.model.DocumentSubtypeStat
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.ROOT_FOLDER_ID
import com.example.model.ScannedFileCandidate
import com.example.model.SortDirection
import com.example.model.SortField
import java.io.File
import java.security.MessageDigest
import java.util.Locale

data class IndexedFileRecord(
    val id: String,
    val filePath: String,
    val parentPath: String,
    val name: String,
    val extension: String,
    val category: FileCategory,
    val docSubType: DocumentSubType,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val createdAt: Long,
    val isDownload: Boolean,
    val scanToken: Long
)

class DeviceFileIndex(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_FILES (
                id TEXT PRIMARY KEY,
                file_path TEXT NOT NULL UNIQUE,
                parent_path TEXT NOT NULL,
                name TEXT NOT NULL,
                extension TEXT NOT NULL,
                category TEXT NOT NULL,
                doc_subtype TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                modified_at INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                is_download INTEGER NOT NULL DEFAULT 0,
                scan_token INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_df_parent ON $TABLE_FILES(parent_path)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_df_category ON $TABLE_FILES(category)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_df_subtype ON $TABLE_FILES(doc_subtype)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_df_modified ON $TABLE_FILES(modified_at DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_df_size ON $TABLE_FILES(size_bytes DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_df_download ON $TABLE_FILES(is_download)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_df_token ON $TABLE_FILES(scan_token)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_df_name ON $TABLE_FILES(name COLLATE NOCASE)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_META (
                file_path TEXT PRIMARY KEY,
                favorite INTEGER NOT NULL DEFAULT 0,
                last_opened_at INTEGER,
                resume_ms INTEGER NOT NULL DEFAULT 0,
                last_pdf_page INTEGER NOT NULL DEFAULT 0,
                pdf_bookmarks TEXT NOT NULL DEFAULT '',
                content_hash TEXT
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 1) {
            onCreate(db)
        }
    }

    fun signaturesInParent(parentPath: String): Map<String, Pair<Long, Long>> {
        val result = HashMap<String, Pair<Long, Long>>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT file_path, size_bytes, modified_at FROM $TABLE_FILES WHERE parent_path = ?",
            arrayOf(parentPath)
        ).use { c ->
            while (c.moveToNext()) {
                result[c.getString(0)] = c.getLong(1) to c.getLong(2)
            }
        }
        return result
    }

    fun touchScanTokenForPaths(paths: List<String>, scanToken: Long) {
        if (paths.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val stmt = db.compileStatement(
                "UPDATE $TABLE_FILES SET scan_token = ? WHERE file_path = ?"
            )
            for (path in paths) {
                stmt.clearBindings()
                stmt.bindLong(1, scanToken)
                stmt.bindString(2, path)
                stmt.executeUpdateDelete()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun upsertBatch(records: List<IndexedFileRecord>) {
        if (records.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val stmt = db.compileStatement(
                """
                INSERT INTO $TABLE_FILES (
                    id, file_path, parent_path, name, extension, category, doc_subtype,
                    mime_type, size_bytes, modified_at, created_at, is_download, scan_token
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(file_path) DO UPDATE SET
                    id = excluded.id,
                    parent_path = excluded.parent_path,
                    name = excluded.name,
                    extension = excluded.extension,
                    category = excluded.category,
                    doc_subtype = excluded.doc_subtype,
                    mime_type = excluded.mime_type,
                    size_bytes = excluded.size_bytes,
                    modified_at = excluded.modified_at,
                    created_at = excluded.created_at,
                    is_download = excluded.is_download,
                    scan_token = excluded.scan_token
                """.trimIndent()
            )
            for (rec in records) {
                stmt.clearBindings()
                stmt.bindString(1, rec.id)
                stmt.bindString(2, rec.filePath)
                stmt.bindString(3, rec.parentPath)
                stmt.bindString(4, rec.name)
                stmt.bindString(5, rec.extension)
                stmt.bindString(6, rec.category.name)
                stmt.bindString(7, rec.docSubType.name)
                stmt.bindString(8, rec.mimeType)
                stmt.bindLong(9, rec.sizeBytes)
                stmt.bindLong(10, rec.modifiedAt)
                stmt.bindLong(11, rec.createdAt)
                stmt.bindLong(12, if (rec.isDownload) 1L else 0L)
                stmt.bindLong(13, rec.scanToken)
                stmt.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun pruneMissingUnderRoot(rootPath: String, activeScanToken: Long): Int {
        val db = writableDatabase
        val normalized = rootPath.trimEnd('/')
        return db.delete(
            TABLE_FILES,
            "(file_path = ? OR file_path LIKE ?) AND scan_token != ?",
            arrayOf(normalized, "$normalized/%", activeScanToken.toString())
        )
    }

    fun deleteByPaths(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val stmt = db.compileStatement("DELETE FROM $TABLE_FILES WHERE file_path = ?")
            for (p in paths) {
                stmt.clearBindings()
                stmt.bindString(1, p)
                stmt.executeUpdateDelete()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteByIds(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val stmt = db.compileStatement("DELETE FROM $TABLE_FILES WHERE id = ?")
            for (id in ids) {
                stmt.clearBindings()
                stmt.bindString(1, id)
                stmt.executeUpdateDelete()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteUnderDirectory(dirPath: String) {
        val normalized = dirPath.trimEnd('/')
        writableDatabase.delete(
            TABLE_FILES,
            "parent_path = ? OR parent_path LIKE ?",
            arrayOf(normalized, "$normalized/%")
        )
    }

    fun clearAllFiles() {
        writableDatabase.delete(TABLE_FILES, null, null)
    }

    fun renameOrMovePath(oldPath: String, newFile: File, isDownload: Boolean) {
        val newPath = newFile.absolutePath
        val newId = deterministicIdForPath(newPath)
        val typeInfo = FileTypeRegistry.classify(newFile.name)
        val subType = if (typeInfo.category == FileCategory.DOCUMENT) {
            FileTypeRegistry.documentSubTypeOf(newFile.name)
        } else {
            DocumentSubType.OTHER
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("id", newId)
                put("file_path", newPath)
                put("parent_path", newFile.parentFile?.absolutePath ?: "")
                put("name", newFile.name)
                put("extension", typeInfo.extension)
                put("category", typeInfo.category.name)
                put("doc_subtype", subType.name)
                put("mime_type", typeInfo.mimeType)
                put("modified_at", newFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis())
                put("is_download", if (isDownload) 1 else 0)
            }
            db.update(TABLE_FILES, cv, "file_path = ?", arrayOf(oldPath))

            val metaCv = ContentValues().apply {
                put("file_path", newPath)
            }
            db.update(TABLE_META, metaCv, "file_path = ?", arrayOf(oldPath))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun insertSingleFile(file: File, isDownload: Boolean): FileEntry {
        val path = file.absolutePath
        val typeInfo = FileTypeRegistry.classify(file.name)
        val subType = if (typeInfo.category == FileCategory.DOCUMENT) {
            FileTypeRegistry.documentSubTypeOf(file.name)
        } else {
            DocumentSubType.OTHER
        }
        val mod = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
        val id = deterministicIdForPath(path)
        upsertBatch(
            listOf(
                IndexedFileRecord(
                    id = id,
                    filePath = path,
                    parentPath = file.parentFile?.absolutePath ?: "",
                    name = file.name,
                    extension = typeInfo.extension,
                    category = typeInfo.category,
                    docSubType = subType,
                    mimeType = typeInfo.mimeType,
                    sizeBytes = file.length().coerceAtLeast(0L),
                    modifiedAt = mod,
                    createdAt = mod,
                    isDownload = isDownload,
                    scanToken = System.currentTimeMillis()
                )
            )
        )
        return queryById(id) ?: FileEntry(
            id = id,
            name = file.name,
            category = typeInfo.category,
            mimeType = typeInfo.mimeType,
            sizeBytes = file.length().coerceAtLeast(0L),
            folderId = ROOT_FOLDER_ID,
            addedAt = mod,
            createdAt = mod,
            modifiedAt = mod,
            externalPath = path,
            isDownload = isDownload
        )
    }

    fun queryById(id: String): FileEntry? {
        val db = readableDatabase
        db.rawQuery(
            """
            SELECT f.id, f.file_path, f.parent_path, f.name, f.extension, f.category,
                   f.doc_subtype, f.mime_type, f.size_bytes, f.modified_at, f.created_at, f.is_download,
                   COALESCE(m.favorite, 0), m.last_opened_at, COALESCE(m.resume_ms, 0),
                   COALESCE(m.last_pdf_page, 0), COALESCE(m.pdf_bookmarks, ''), m.content_hash
            FROM $TABLE_FILES f
            LEFT JOIN $TABLE_META m ON f.file_path = m.file_path
            WHERE f.id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(id)
        ).use { c ->
            return if (c.moveToFirst()) readEntryFromCursor(c) else null
        }
    }

    fun queryByPath(path: String): FileEntry? {
        val db = readableDatabase
        db.rawQuery(
            """
            SELECT f.id, f.file_path, f.parent_path, f.name, f.extension, f.category,
                   f.doc_subtype, f.mime_type, f.size_bytes, f.modified_at, f.created_at, f.is_download,
                   COALESCE(m.favorite, 0), m.last_opened_at, COALESCE(m.resume_ms, 0),
                   COALESCE(m.last_pdf_page, 0), COALESCE(m.pdf_bookmarks, ''), m.content_hash
            FROM $TABLE_FILES f
            LEFT JOIN $TABLE_META m ON f.file_path = m.file_path
            WHERE f.file_path = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(path)
        ).use { c ->
            return if (c.moveToFirst()) readEntryFromCursor(c) else null
        }
    }

    fun queryByIds(ids: Set<String>): List<FileEntry> {
        if (ids.isEmpty()) return emptyList()
        val placeholders = ids.joinToString(",") { "?" }
        val results = mutableListOf<FileEntry>()
        readableDatabase.rawQuery(
            """
            SELECT f.id, f.file_path, f.parent_path, f.name, f.extension, f.category,
                   f.doc_subtype, f.mime_type, f.size_bytes, f.modified_at, f.created_at, f.is_download,
                   COALESCE(m.favorite, 0), m.last_opened_at, COALESCE(m.resume_ms, 0),
                   COALESCE(m.last_pdf_page, 0), COALESCE(m.pdf_bookmarks, ''), m.content_hash
            FROM $TABLE_FILES f
            LEFT JOIN $TABLE_META m ON f.file_path = m.file_path
            WHERE f.id IN ($placeholders)
            """.trimIndent(),
            ids.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                results.add(readEntryFromCursor(c))
            }
        }
        return results
    }

    fun queryMetaForPaths(paths: List<String>): Map<String, FileEntryMeta> {
        if (paths.isEmpty()) return emptyMap()
        val result = HashMap<String, FileEntryMeta>()
        val db = readableDatabase
        paths.chunked(200).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            db.rawQuery(
                """
                SELECT file_path, favorite, last_opened_at, resume_ms, last_pdf_page, pdf_bookmarks, content_hash
                FROM $TABLE_META
                WHERE file_path IN ($placeholders)
                """.trimIndent(),
                chunk.toTypedArray()
            ).use { c ->
                while (c.moveToNext()) {
                    val path = c.getString(0)
                    result[path] = FileEntryMeta(
                        favorite = c.getInt(1) != 0,
                        lastOpenedAt = if (c.isNull(2)) null else c.getLong(2),
                        resumeMs = c.getLong(3),
                        lastPdfPage = c.getInt(4),
                        pdfBookmarks = parseBookmarks(c.getString(5)),
                        contentHash = if (c.isNull(6)) null else c.getString(6)
                    )
                }
            }
        }
        return result
    }

    fun queryPaged(
        collection: DeviceCollectionFilter = DeviceCollectionFilter.ALL,
        folderPath: String? = null,
        query: String = "",
        sortField: SortField = SortField.NAME,
        sortDirection: SortDirection = SortDirection.ASC,
        favoritesOnly: Boolean = false,
        openedRecentOnly: Boolean = false,
        limit: Int = DEFAULT_PAGE_SIZE,
        offset: Int = 0,
        recentCutoffMs: Long = defaultRecentCutoffMs(),
        largeThresholdBytes: Long = DEFAULT_LARGE_FILE_BYTES
    ): List<FileEntry> {
        val (whereClause, args) = buildWhereClause(
            collection = collection,
            folderPath = folderPath,
            query = query,
            favoritesOnly = favoritesOnly,
            openedRecentOnly = openedRecentOnly,
            recentCutoffMs = recentCutoffMs,
            largeThresholdBytes = largeThresholdBytes
        )
        val orderBy = buildOrderByClause(sortField, sortDirection)
        val sql = """
            SELECT f.id, f.file_path, f.parent_path, f.name, f.extension, f.category,
                   f.doc_subtype, f.mime_type, f.size_bytes, f.modified_at, f.created_at, f.is_download,
                   COALESCE(m.favorite, 0), m.last_opened_at, COALESCE(m.resume_ms, 0),
                   COALESCE(m.last_pdf_page, 0), COALESCE(m.pdf_bookmarks, ''), m.content_hash
            FROM $TABLE_FILES f
            LEFT JOIN $TABLE_META m ON f.file_path = m.file_path
            WHERE $whereClause
            ORDER BY $orderBy
            LIMIT ? OFFSET ?
        """.trimIndent()
        val fullArgs = args + arrayOf(limit.toString(), offset.toString())
        val items = mutableListOf<FileEntry>()
        readableDatabase.rawQuery(sql, fullArgs).use { c ->
            while (c.moveToNext()) {
                items.add(readEntryFromCursor(c))
            }
        }
        return items
    }

    fun countMatching(
        collection: DeviceCollectionFilter = DeviceCollectionFilter.ALL,
        folderPath: String? = null,
        query: String = "",
        favoritesOnly: Boolean = false,
        openedRecentOnly: Boolean = false,
        recentCutoffMs: Long = defaultRecentCutoffMs(),
        largeThresholdBytes: Long = DEFAULT_LARGE_FILE_BYTES
    ): Int {
        val (whereClause, args) = buildWhereClause(
            collection = collection,
            folderPath = folderPath,
            query = query,
            favoritesOnly = favoritesOnly,
            openedRecentOnly = openedRecentOnly,
            recentCutoffMs = recentCutoffMs,
            largeThresholdBytes = largeThresholdBytes
        )
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_FILES f LEFT JOIN $TABLE_META m ON f.file_path = m.file_path WHERE $whereClause",
            args
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun queryMediaItems(kind: MediaKind? = null, limit: Int = 500): List<MediaItem> {
        val catFilter = when (kind) {
            MediaKind.VIDEO -> "f.category = '${FileCategory.VIDEO.name}'"
            MediaKind.AUDIO -> "f.category = '${FileCategory.AUDIO.name}'"
            null -> "f.category IN ('${FileCategory.VIDEO.name}', '${FileCategory.AUDIO.name}')"
        }
        val sql = """
            SELECT f.id, f.file_path, f.parent_path, f.name, f.extension, f.category,
                   f.doc_subtype, f.mime_type, f.size_bytes, f.modified_at, f.created_at, f.is_download,
                   COALESCE(m.favorite, 0), m.last_opened_at, COALESCE(m.resume_ms, 0),
                   COALESCE(m.last_pdf_page, 0), COALESCE(m.pdf_bookmarks, ''), m.content_hash
            FROM $TABLE_FILES f
            LEFT JOIN $TABLE_META m ON f.file_path = m.file_path
            WHERE $catFilter
            ORDER BY f.modified_at DESC
            LIMIT ?
        """.trimIndent()
        val list = mutableListOf<MediaItem>()
        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                readEntryFromCursor(c).toMediaItemOrNull()?.let { list.add(it) }
            }
        }
        return list
    }

    fun queryTopRecent(limit: Int = 10): List<FileEntry> {
        return queryPaged(
            collection = DeviceCollectionFilter.ALL,
            sortField = SortField.DATE_MODIFIED,
            sortDirection = SortDirection.DESC,
            limit = limit,
            offset = 0
        )
    }

    fun queryTopLargest(limit: Int = 10): List<FileEntry> {
        return queryPaged(
            collection = DeviceCollectionFilter.ALL,
            sortField = SortField.SIZE,
            sortDirection = SortDirection.DESC,
            limit = limit,
            offset = 0
        )
    }

    fun queryStats(
        recentCutoffMs: Long = defaultRecentCutoffMs(),
        largeThresholdBytes: Long = DEFAULT_LARGE_FILE_BYTES
    ): DeviceStorageIndexStats {
        val db = readableDatabase
        var totalFiles = 0
        var totalBytes = 0L
        var downloadsCount = 0
        var downloadsBytes = 0L
        var recentCount = 0
        var largeCount = 0

        db.rawQuery(
            """
            SELECT COUNT(*), COALESCE(SUM(size_bytes), 0),
                   COALESCE(SUM(CASE WHEN is_download = 1 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN is_download = 1 THEN size_bytes ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN modified_at >= ? THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN size_bytes >= ? THEN 1 ELSE 0 END), 0)
            FROM $TABLE_FILES
            """.trimIndent(),
            arrayOf(recentCutoffMs.toString(), largeThresholdBytes.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                totalFiles = c.getInt(0)
                totalBytes = c.getLong(1)
                downloadsCount = c.getInt(2)
                downloadsBytes = c.getLong(3)
                recentCount = c.getInt(4)
                largeCount = c.getInt(5)
            }
        }

        val catMap = mutableMapOf<FileCategory, Pair<Int, Long>>()
        db.rawQuery(
            "SELECT category, COUNT(*), COALESCE(SUM(size_bytes), 0) FROM $TABLE_FILES GROUP BY category",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val cat = try {
                    FileCategory.valueOf(c.getString(0))
                } catch (_: Exception) {
                    FileCategory.OTHER
                }
                val prev = catMap[cat] ?: (0 to 0L)
                catMap[cat] = (prev.first + c.getInt(1)) to (prev.second + c.getLong(2))
            }
        }

        val subtypeList = mutableListOf<DocumentSubtypeStat>()
        db.rawQuery(
            """
            SELECT doc_subtype, COUNT(*), COALESCE(SUM(size_bytes), 0)
            FROM $TABLE_FILES
            WHERE category = ?
            GROUP BY doc_subtype
            """.trimIndent(),
            arrayOf(FileCategory.DOCUMENT.name)
        ).use { c ->
            while (c.moveToNext()) {
                val sub = try {
                    DocumentSubType.valueOf(c.getString(0))
                } catch (_: Exception) {
                    DocumentSubType.OTHER
                }
                subtypeList.add(DocumentSubtypeStat(sub, c.getInt(1), c.getLong(2)))
            }
        }

        return DeviceStorageIndexStats(
            totalFiles = totalFiles,
            totalBytes = totalBytes,
            downloadsCount = downloadsCount,
            downloadsBytes = downloadsBytes,
            recentCount = recentCount,
            largeCount = largeCount,
            categoryTotals = catMap,
            documentSubtypes = subtypeList.sortedByDescending { it.totalBytes }
        )
    }

    fun queryScanCandidates(limit: Int = 5000, offset: Int = 0): List<ScannedFileCandidate> {
        val list = mutableListOf<ScannedFileCandidate>()
        readableDatabase.rawQuery(
            """
            SELECT id, file_path, parent_path, name, category, mime_type, size_bytes, modified_at
            FROM $TABLE_FILES
            ORDER BY size_bytes DESC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            arrayOf(limit.toString(), offset.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val cat = try {
                    FileCategory.valueOf(c.getString(4))
                } catch (_: Exception) {
                    FileCategory.OTHER
                }
                val path = c.getString(1)
                val parent = c.getString(2)
                list.add(
                    ScannedFileCandidate(
                        id = c.getString(0),
                        name = c.getString(3),
                        category = cat,
                        mimeType = c.getString(5),
                        sizeBytes = c.getLong(6),
                        modifiedAt = c.getLong(7),
                        locationLabel = parent.substringAfterLast('/').ifBlank { "Device Storage" },
                        libraryFileId = c.getString(0),
                        localFilePath = path,
                        externalUriString = null,
                        isReadOnlyExternal = false
                    )
                )
            }
        }
        return list
    }

    fun toggleFavoriteByPath(filePath: String): Boolean {
        val existing = queryMetaForPaths(listOf(filePath))[filePath]
        val nextFav = !(existing?.favorite ?: false)
        upsertMeta(
            filePath = filePath,
            favorite = nextFav,
            lastOpenedAt = existing?.lastOpenedAt,
            resumeMs = existing?.resumeMs ?: 0L,
            lastPdfPage = existing?.lastPdfPage ?: 0,
            pdfBookmarks = existing?.pdfBookmarks ?: emptyList(),
            contentHash = existing?.contentHash
        )
        return nextFav
    }

    fun recordOpenedByPath(filePath: String, nowMs: Long = System.currentTimeMillis()) {
        val existing = queryMetaForPaths(listOf(filePath))[filePath]
        upsertMeta(
            filePath = filePath,
            favorite = existing?.favorite ?: false,
            lastOpenedAt = nowMs,
            resumeMs = existing?.resumeMs ?: 0L,
            lastPdfPage = existing?.lastPdfPage ?: 0,
            pdfBookmarks = existing?.pdfBookmarks ?: emptyList(),
            contentHash = existing?.contentHash
        )
    }

    fun saveResumeByPath(filePath: String, resumeMs: Long) {
        val existing = queryMetaForPaths(listOf(filePath))[filePath]
        upsertMeta(
            filePath = filePath,
            favorite = existing?.favorite ?: false,
            lastOpenedAt = existing?.lastOpenedAt,
            resumeMs = resumeMs.coerceAtLeast(0L),
            lastPdfPage = existing?.lastPdfPage ?: 0,
            pdfBookmarks = existing?.pdfBookmarks ?: emptyList(),
            contentHash = existing?.contentHash
        )
    }

    fun savePdfStateByPath(filePath: String, page: Int, bookmarks: List<Int>) {
        val existing = queryMetaForPaths(listOf(filePath))[filePath]
        upsertMeta(
            filePath = filePath,
            favorite = existing?.favorite ?: false,
            lastOpenedAt = existing?.lastOpenedAt,
            resumeMs = existing?.resumeMs ?: 0L,
            lastPdfPage = page.coerceAtLeast(0),
            pdfBookmarks = bookmarks.distinct().sorted(),
            contentHash = existing?.contentHash
        )
    }

    fun saveContentHashByPath(filePath: String, hash: String) {
        val existing = queryMetaForPaths(listOf(filePath))[filePath]
        upsertMeta(
            filePath = filePath,
            favorite = existing?.favorite ?: false,
            lastOpenedAt = existing?.lastOpenedAt,
            resumeMs = existing?.resumeMs ?: 0L,
            lastPdfPage = existing?.lastPdfPage ?: 0,
            pdfBookmarks = existing?.pdfBookmarks ?: emptyList(),
            contentHash = hash
        )
    }

    fun clearPlaybackMeta() {
        val db = writableDatabase
        val cv = ContentValues().apply {
            putNull("last_opened_at")
            put("resume_ms", 0L)
        }
        db.update(TABLE_META, cv, null, null)
    }

    private fun upsertMeta(
        filePath: String,
        favorite: Boolean,
        lastOpenedAt: Long?,
        resumeMs: Long,
        lastPdfPage: Int,
        pdfBookmarks: List<Int>,
        contentHash: String?
    ) {
        val cv = ContentValues().apply {
            put("file_path", filePath)
            put("favorite", if (favorite) 1 else 0)
            if (lastOpenedAt != null) put("last_opened_at", lastOpenedAt) else putNull("last_opened_at")
            put("resume_ms", resumeMs)
            put("last_pdf_page", lastPdfPage)
            put("pdf_bookmarks", pdfBookmarks.joinToString(","))
            if (contentHash != null) put("content_hash", contentHash) else putNull("content_hash")
        }
        writableDatabase.insertWithOnConflict(TABLE_META, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun buildWhereClause(
        collection: DeviceCollectionFilter,
        folderPath: String?,
        query: String,
        favoritesOnly: Boolean,
        openedRecentOnly: Boolean,
        recentCutoffMs: Long,
        largeThresholdBytes: Long
    ): Pair<String, Array<String>> {
        val clauses = mutableListOf("1 = 1")
        val args = mutableListOf<String>()

        if (!folderPath.isNullOrBlank()) {
            val normalized = folderPath.trimEnd('/')
            clauses.add("(f.parent_path = ? OR f.parent_path LIKE ?)")
            args.add(normalized)
            args.add("$normalized/%")
        }

        if (query.isNotBlank()) {
            val like = "%${query.trim().lowercase(Locale.ROOT)}%"
            clauses.add("(LOWER(f.name) LIKE ? OR LOWER(f.parent_path) LIKE ?)")
            args.add(like)
            args.add(like)
        }

        if (favoritesOnly) {
            clauses.add("COALESCE(m.favorite, 0) = 1")
        }
        if (openedRecentOnly) {
            clauses.add("m.last_opened_at IS NOT NULL")
        }

        when (collection) {
            DeviceCollectionFilter.ALL -> {}
            DeviceCollectionFilter.VIDEOS -> {
                clauses.add("f.category = ?")
                args.add(FileCategory.VIDEO.name)
            }
            DeviceCollectionFilter.IMAGES -> {
                clauses.add("f.category = ?")
                args.add(FileCategory.IMAGE.name)
            }
            DeviceCollectionFilter.AUDIO -> {
                clauses.add("f.category = ?")
                args.add(FileCategory.AUDIO.name)
            }
            DeviceCollectionFilter.PDF -> {
                clauses.add("f.category = ? AND f.doc_subtype = ?")
                args.add(FileCategory.DOCUMENT.name)
                args.add(DocumentSubType.PDF.name)
            }
            DeviceCollectionFilter.WORD -> {
                clauses.add("f.category = ? AND f.doc_subtype = ?")
                args.add(FileCategory.DOCUMENT.name)
                args.add(DocumentSubType.WORD.name)
            }
            DeviceCollectionFilter.EXCEL -> {
                clauses.add("f.category = ? AND f.doc_subtype = ?")
                args.add(FileCategory.DOCUMENT.name)
                args.add(DocumentSubType.EXCEL.name)
            }
            DeviceCollectionFilter.POWERPOINT -> {
                clauses.add("f.category = ? AND f.doc_subtype = ?")
                args.add(FileCategory.DOCUMENT.name)
                args.add(DocumentSubType.POWERPOINT.name)
            }
            DeviceCollectionFilter.TEXT -> {
                clauses.add("f.category = ? AND f.doc_subtype = ?")
                args.add(FileCategory.DOCUMENT.name)
                args.add(DocumentSubType.TEXT.name)
            }
            DeviceCollectionFilter.ARCHIVES -> {
                clauses.add("f.category = ?")
                args.add(FileCategory.ARCHIVE.name)
            }
            DeviceCollectionFilter.APK -> {
                clauses.add("f.category = ?")
                args.add(FileCategory.APK.name)
            }
            DeviceCollectionFilter.OTHER -> {
                clauses.add("f.category = ?")
                args.add(FileCategory.OTHER.name)
            }
            DeviceCollectionFilter.DOWNLOADS -> {
                clauses.add("f.is_download = 1")
            }
            DeviceCollectionFilter.RECENT -> {
                clauses.add("f.modified_at >= ?")
                args.add(recentCutoffMs.toString())
            }
            DeviceCollectionFilter.LARGE -> {
                clauses.add("f.size_bytes >= ?")
                args.add(largeThresholdBytes.toString())
            }
        }
        return clauses.joinToString(" AND ") to args.toTypedArray()
    }

    private fun buildOrderByClause(sortField: SortField, sortDirection: SortDirection): String {
        val dir = if (sortDirection == SortDirection.ASC) "ASC" else "DESC"
        return when (sortField) {
            SortField.NAME -> "f.name COLLATE NOCASE $dir"
            SortField.DATE_MODIFIED -> "f.modified_at $dir, f.name COLLATE NOCASE ASC"
            SortField.SIZE -> "f.size_bytes $dir, f.name COLLATE NOCASE ASC"
            SortField.TYPE -> "f.category ASC, f.extension COLLATE NOCASE $dir, f.name COLLATE NOCASE ASC"
        }
    }

    private fun readEntryFromCursor(c: Cursor): FileEntry {
        val cat = try {
            FileCategory.valueOf(c.getString(5))
        } catch (_: Exception) {
            FileCategory.OTHER
        }
        return FileEntry(
            id = c.getString(0),
            name = c.getString(3),
            storedName = "",
            category = cat,
            mimeType = c.getString(7),
            sizeBytes = c.getLong(8),
            durationMs = 0L,
            folderId = ROOT_FOLDER_ID,
            favorite = c.getInt(12) != 0,
            lastOpenedAt = if (c.isNull(13)) null else c.getLong(13),
            resumeMs = c.getLong(14),
            addedAt = c.getLong(9),
            createdAt = c.getLong(10),
            modifiedAt = c.getLong(9),
            contentHash = if (c.isNull(17)) null else c.getString(17),
            lastPdfPage = c.getInt(15),
            pdfBookmarks = parseBookmarks(c.getString(16)),
            externalPath = c.getString(1),
            isDownload = c.getInt(11) != 0
        )
    }

    private fun parseBookmarks(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(",").mapNotNull { it.trim().toIntOrNull() }.distinct().sorted()
    }

    data class FileEntryMeta(
        val favorite: Boolean,
        val lastOpenedAt: Long?,
        val resumeMs: Long,
        val lastPdfPage: Int,
        val pdfBookmarks: List<Int>,
        val contentHash: String?
    )

    companion object {
        private const val DB_NAME = "pd_player_device_index.db"
        private const val DB_VERSION = 1
        private const val TABLE_FILES = "device_files"
        private const val TABLE_META = "file_user_meta"

        const val DEFAULT_PAGE_SIZE = 80
        const val DEFAULT_LARGE_FILE_BYTES = 25L * 1024L * 1024L
        const val RECENT_WINDOW_DAYS = 14L

        fun defaultRecentCutoffMs(nowMs: Long = System.currentTimeMillis()): Long =
            (nowMs - RECENT_WINDOW_DAYS * 86_400_000L).coerceAtLeast(0L)

        fun deterministicIdForPath(filePath: String): String {
            val md = MessageDigest.getInstance("SHA-1")
            val digest = md.digest(filePath.toByteArray(Charsets.UTF_8))
            val hex = digest.take(10).joinToString("") { "%02x".format(it) }
            return "dev_$hex"
        }
    }
}
