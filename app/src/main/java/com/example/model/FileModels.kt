package com.example.model

import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
enum class FileCategory(val label: String) {
    IMAGE("Images"),
    VIDEO("Videos"),
    AUDIO("Audio"),
    DOCUMENT("Documents"),
    ARCHIVE("Compressed"),
    APK("Installers"),
    OTHER("Other")
}

enum class ViewerCapability(val label: String) {
    IN_APP_MEDIA("Built-in player"),
    IN_APP_IMAGE("Built-in image viewer"),
    IN_APP_PDF("Built-in PDF viewer"),
    IN_APP_TEXT("Built-in text viewer"),
    IN_APP_ARCHIVE("Built-in ZIP manager"),
    IN_APP_APK_INFO("APK package inspector"),
    EXTERNAL_ONLY("External app viewer")
}

data class FileTypeInfo(
    val extension: String,
    val category: FileCategory,
    val mimeType: String,
    val viewerCapability: ViewerCapability
)

object FileTypeRegistry {
    val IMAGE_IN_APP = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    val IMAGE_ALL = IMAGE_IN_APP + "svg"

    val TEXT_EXTENSIONS = setOf("txt", "csv", "json", "xml", "log", "md", "srt", "vtt")
    val OFFICE_EXTENSIONS = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx")
    val DOCUMENT_EXTENSIONS = setOf("pdf", "rtf") + TEXT_EXTENSIONS + OFFICE_EXTENSIONS

    val ARCHIVE_IN_APP = setOf("zip")
    val ARCHIVE_ALL = ARCHIVE_IN_APP + setOf("rar", "7z", "tar", "gz")

    val WORD_EXTENSIONS = setOf("doc", "docx", "rtf", "odt")
    val EXCEL_EXTENSIONS = setOf("xls", "xlsx", "ods", "csv")
    val POWERPOINT_EXTENSIONS = setOf("ppt", "pptx", "odp")

    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot < 0 || dot == name.length - 1) return ""
        return name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun documentSubTypeOf(name: String): DocumentSubType {
        val ext = extensionOf(name)
        return when {
            ext == "pdf" -> DocumentSubType.PDF
            ext in WORD_EXTENSIONS -> DocumentSubType.WORD
            ext in EXCEL_EXTENSIONS -> DocumentSubType.EXCEL
            ext in POWERPOINT_EXTENSIONS -> DocumentSubType.POWERPOINT
            ext in TEXT_EXTENSIONS -> DocumentSubType.TEXT
            else -> DocumentSubType.OTHER
        }
    }

    fun classify(name: String, hintedMime: String? = null): FileTypeInfo {
        val ext = extensionOf(name)
        val mime = mimeTypeFor(ext, hintedMime)
        return when {
            ext in VIDEO_EXTENSIONS -> FileTypeInfo(ext, FileCategory.VIDEO, mime, ViewerCapability.IN_APP_MEDIA)
            ext in AUDIO_EXTENSIONS -> FileTypeInfo(ext, FileCategory.AUDIO, mime, ViewerCapability.IN_APP_MEDIA)
            ext in IMAGE_IN_APP -> FileTypeInfo(ext, FileCategory.IMAGE, mime, ViewerCapability.IN_APP_IMAGE)
            ext == "svg" -> FileTypeInfo(ext, FileCategory.IMAGE, mime, ViewerCapability.EXTERNAL_ONLY)
            ext == "pdf" -> FileTypeInfo(ext, FileCategory.DOCUMENT, mime, ViewerCapability.IN_APP_PDF)
            ext in TEXT_EXTENSIONS -> FileTypeInfo(ext, FileCategory.DOCUMENT, mime, ViewerCapability.IN_APP_TEXT)
            ext == "rtf" -> FileTypeInfo(ext, FileCategory.DOCUMENT, mime, ViewerCapability.IN_APP_TEXT)
            ext in OFFICE_EXTENSIONS -> FileTypeInfo(ext, FileCategory.DOCUMENT, mime, ViewerCapability.EXTERNAL_ONLY)
            ext in ARCHIVE_IN_APP -> FileTypeInfo(ext, FileCategory.ARCHIVE, mime, ViewerCapability.IN_APP_ARCHIVE)
            ext in ARCHIVE_ALL -> FileTypeInfo(ext, FileCategory.ARCHIVE, mime, ViewerCapability.EXTERNAL_ONLY)
            ext == "apk" -> FileTypeInfo(ext, FileCategory.APK, mime, ViewerCapability.IN_APP_APK_INFO)
            else -> when {
                mime.startsWith("video/") -> FileTypeInfo(ext, FileCategory.VIDEO, mime, ViewerCapability.IN_APP_MEDIA)
                mime.startsWith("audio/") -> FileTypeInfo(ext, FileCategory.AUDIO, mime, ViewerCapability.IN_APP_MEDIA)
                mime.startsWith("image/") && !mime.contains("svg") ->
                    FileTypeInfo(ext, FileCategory.IMAGE, mime, ViewerCapability.IN_APP_IMAGE)
                mime == "application/pdf" -> FileTypeInfo(ext, FileCategory.DOCUMENT, mime, ViewerCapability.IN_APP_PDF)
                mime.startsWith("text/") -> FileTypeInfo(ext, FileCategory.DOCUMENT, mime, ViewerCapability.IN_APP_TEXT)
                else -> FileTypeInfo(ext, FileCategory.OTHER, mime, ViewerCapability.EXTERNAL_ONLY)
            }
        }
    }

    fun mimeTypeFor(ext: String, hintedMime: String? = null): String {
        val normalized = ext.lowercase(Locale.ROOT)
        return when (normalized) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "pdf" -> "application/pdf"
            "txt", "log", "md", "srt", "vtt" -> "text/plain"
            "csv" -> "text/csv"
            "json" -> "application/json"
            "xml" -> "application/xml"
            "rtf" -> "application/rtf"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "webm" -> "video/webm"
            "3gp" -> "video/3gpp"
            "ts" -> "video/mp2t"
            "mpeg", "mpg" -> "video/mpeg"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "aac" -> "audio/aac"
            "m4a" -> "audio/mp4"
            "ogg", "oga" -> "audio/ogg"
            "opus" -> "audio/opus"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            "tar" -> "application/x-tar"
            "gz" -> "application/gzip"
            "apk" -> "application/vnd.android.package-archive"
            else -> hintedMime?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        }
    }
}

@Serializable
data class FileEntry(
    val id: String,
    val name: String,
    val storedName: String = "",
    val category: FileCategory,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val folderId: String = ROOT_FOLDER_ID,
    val favorite: Boolean = false,
    val lastOpenedAt: Long? = null,
    val resumeMs: Long = 0L,
    val addedAt: Long = 0L,
    val createdAt: Long = 0L,
    val modifiedAt: Long = 0L,
    val externalUri: String? = null,
    val sourceTreeUri: String? = null,
    val contentHash: String? = null,
    val lastPdfPage: Int = 0,
    val pdfBookmarks: List<Int> = emptyList(),
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val externalPath: String? = null,
    val isDownload: Boolean = false
) {
    val isLinkedExternal: Boolean
        get() = !externalUri.isNullOrBlank()

    val isDeviceFile: Boolean
        get() = !externalPath.isNullOrBlank()

    val mediaKindOrNull: MediaKind?
        get() = when (category) {
            FileCategory.VIDEO -> MediaKind.VIDEO
            FileCategory.AUDIO -> MediaKind.AUDIO
            else -> null
        }

    fun toMediaItemOrNull(): MediaItem? {
        val kind = mediaKindOrNull ?: return null
        return MediaItem(
            id = id,
            name = name,
            storedName = storedName,
            kind = kind,
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            folderId = folderId,
            favorite = favorite,
            lastPlayedAt = lastOpenedAt,
            resumeMs = resumeMs,
            addedAt = addedAt,
            externalUri = externalUri,
            sourceTreeUri = sourceTreeUri,
            contentHash = contentHash,
            title = title,
            artist = artist,
            album = album,
            mimeType = mimeType,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            externalPath = externalPath
        )
    }

    companion object {
        fun fromMediaItem(item: MediaItem): FileEntry {
            val cat = if (item.kind == MediaKind.VIDEO) FileCategory.VIDEO else FileCategory.AUDIO
            val info = FileTypeRegistry.classify(item.name, item.mimeType)
            return FileEntry(
                id = item.id,
                name = item.name,
                storedName = item.storedName,
                category = cat,
                mimeType = item.mimeType ?: info.mimeType,
                sizeBytes = item.sizeBytes,
                durationMs = item.durationMs,
                folderId = item.folderId,
                favorite = item.favorite,
                lastOpenedAt = item.lastPlayedAt,
                resumeMs = item.resumeMs,
                addedAt = item.addedAt,
                createdAt = item.addedAt,
                modifiedAt = item.addedAt,
                externalUri = item.externalUri,
                sourceTreeUri = item.sourceTreeUri,
                contentHash = item.contentHash,
                title = item.title,
                artist = item.artist,
                album = item.album,
                videoWidth = item.videoWidth,
                videoHeight = item.videoHeight,
                externalPath = item.externalPath
            )
        }
    }
}

@Serializable
data class RecycleBinEntry(
    val id: String,
    val entry: FileEntry,
    val recycledFileName: String,
    val deletedAt: Long,
    val originalFolderId: String,
    val originalFolderPath: String
)

@Serializable
data class CachedFileHash(
    val sizeBytes: Long,
    val modifiedAt: Long,
    val sha256: String
)

@Serializable
data class DuplicateScanHistoryEntry(
    val id: String,
    val scannedAt: Long,
    val filesScanned: Int,
    val duplicateGroupCount: Int,
    val duplicateFileCount: Int,
    val reclaimableBytes: Long,
    val cancelled: Boolean = false
)

@Serializable
data class PersistedLibraryPayloadV2(
    val files: List<FileEntry> = emptyList(),
    val folders: List<LibraryFolder> = emptyList(),
    val playlists: List<SavedPlaylist> = emptyList(),
    val linkedFolders: List<LinkedFolder> = emptyList(),
    val recycleBin: List<RecycleBinEntry> = emptyList(),
    val hashCache: Map<String, CachedFileHash> = emptyMap(),
    val duplicateHistory: List<DuplicateScanHistoryEntry> = emptyList()
)

@Serializable
enum class DocumentSubType(val label: String) {
    PDF("PDF"),
    WORD("Word"),
    EXCEL("Excel"),
    POWERPOINT("PowerPoint"),
    TEXT("Text"),
    OTHER("Other docs")
}

enum class DeviceCollectionFilter(val label: String) {
    ALL("All"),
    VIDEOS("Videos"),
    IMAGES("Images"),
    AUDIO("Audio"),
    PDF("PDF"),
    WORD("Word"),
    EXCEL("Excel"),
    POWERPOINT("PowerPoint"),
    TEXT("Text"),
    ARCHIVES("Archives"),
    APK("APK"),
    OTHER("Other"),
    DOWNLOADS("Downloads"),
    RECENT("Recent"),
    LARGE("Large files")
}

data class StoragePermissionStatus(
    val isGranted: Boolean = false,
    val requiresAllFilesSettings: Boolean = false,
    val shouldShowRationale: Boolean = false,
    val statusLabel: String = "Permission required",
    val explanation: String = ""
)

data class DeviceScanState(
    val isScanning: Boolean = false,
    val scannedFiles: Int = 0,
    val scannedDirectories: Int = 0,
    val currentDirectory: String = "",
    val lastScanAt: Long? = null,
    val totalIndexedFiles: Int = 0,
    val totalIndexedBytes: Long = 0L,
    val error: String? = null
)

data class DeviceDirectoryNode(
    val path: String,
    val name: String,
    val childFileCount: Int,
    val childDirCount: Int,
    val modifiedAt: Long,
    val isProtected: Boolean = false,
    val isReadable: Boolean = true
)

data class DocumentSubtypeStat(
    val subtype: DocumentSubType,
    val fileCount: Int,
    val totalBytes: Long
)

data class DeviceStorageIndexStats(
    val totalFiles: Int = 0,
    val totalBytes: Long = 0L,
    val downloadsCount: Int = 0,
    val downloadsBytes: Long = 0L,
    val recentCount: Int = 0,
    val largeCount: Int = 0,
    val categoryTotals: Map<FileCategory, Pair<Int, Long>> = emptyMap(),
    val documentSubtypes: List<DocumentSubtypeStat> = emptyList()
)

enum class SortField(val label: String) {
    NAME("Name"),
    DATE_MODIFIED("Date modified"),
    SIZE("Size"),
    TYPE("Type")
}

enum class SortDirection(val label: String) {
    ASC("Ascending"),
    DESC("Descending")
}

enum class ViewLayoutMode {
    LIST,
    GRID
}

enum class FileSectionMode(val label: String) {
    OVERVIEW("Overview"),
    ALL_FILES("All files"),
    FOLDERS("Folders"),
    RECENT("Recent"),
    FAVORITES("Favorites"),
    PLAYLISTS("Playlists")
}

data class SafDocumentNode(
    val uriString: String,
    val treeUriString: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val mimeType: String?,
    val category: FileCategory,
    val canWrite: Boolean,
    val canDelete: Boolean
)

data class StorageVolumeSummary(
    val id: String,
    val description: String,
    val isPrimary: Boolean,
    val isRemovable: Boolean,
    val state: String,
    val totalBytes: Long?,
    val availableBytes: Long?,
    val mountPath: String?
)

data class CategoryBreakdown(
    val category: FileCategory,
    val fileCount: Int,
    val totalBytes: Long
)

data class StorageOverview(
    val deviceTotalBytes: Long,
    val deviceAvailableBytes: Long,
    val deviceUsedBytes: Long,
    val appPrivateBytes: Long,
    val linkedAccessibleBytes: Long,
    val recycleBinBytes: Long,
    val categories: List<CategoryBreakdown>,
    val volumes: List<StorageVolumeSummary>,
    val scannedFileCount: Int,
    val linkedUnreadableCount: Int,
    val deviceIndexedFiles: Int = 0,
    val deviceIndexedBytes: Long = 0L,
    val downloadsCount: Int = 0,
    val downloadsBytes: Long = 0L,
    val documentSubtypes: List<DocumentSubtypeStat> = emptyList(),
    val recentFiles: List<FileEntry> = emptyList(),
    val largestFiles: List<FileEntry> = emptyList(),
    val hasAllFilesPermission: Boolean = false
) {
    val totalAccessibleBytes: Long
        get() = appPrivateBytes + linkedAccessibleBytes + recycleBinBytes + deviceIndexedBytes

    val osAndOtherAppsBytes: Long
        get() = (deviceUsedBytes - appPrivateBytes - recycleBinBytes - deviceIndexedBytes).coerceAtLeast(0L)
}

data class ScannedFileCandidate(
    val id: String,
    val name: String,
    val category: FileCategory,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val locationLabel: String,
    val libraryFileId: String? = null,
    val localFilePath: String? = null,
    val externalUriString: String? = null,
    val isReadOnlyExternal: Boolean = false
)

data class DuplicateGroup(
    val sha256: String,
    val sizeBytes: Long,
    val files: List<ScannedFileCandidate>
) {
    val reclaimableBytes: Long
        get() = sizeBytes * (files.size - 1).coerceAtLeast(0)
}

data class DuplicateScanProgress(
    val isScanning: Boolean = false,
    val phaseLabel: String = "",
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val currentFileName: String = ""
)

data class ArchiveEntryItem(
    val entryPath: String,
    val displayName: String,
    val isDirectory: Boolean,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val modifiedAt: Long,
    val crc: Long
)

enum class ArchiveConflictStrategy(val label: String, val description: String) {
    RENAME("Keep both (rename)", "Adds a numeric suffix if a file with the same name already exists"),
    SKIP("Skip existing", "Leaves existing destination files untouched"),
    OVERWRITE("Overwrite existing", "Replaces existing destination files with extracted entries")
}

data class ArchiveProgress(
    val isRunning: Boolean = false,
    val processedEntries: Int = 0,
    val totalEntries: Int = 0,
    val currentEntry: String = ""
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val apkSizeBytes: Long,
    val totalStorageBytes: Long? = null,
    val dataBytes: Long? = null,
    val cacheBytes: Long? = null,
    val firstInstallTime: Long = 0L,
    val lastUpdateTime: Long = 0L
)

data class ApkInspectionInfo(
    val fileName: String,
    val packageName: String,
    val appLabel: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int?,
    val targetSdk: Int?,
    val permissionsCount: Int,
    val sizeBytes: Long
)

fun formatDateShort(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Unknown date"
    val fmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    return fmt.format(Date(timestampMs))
}

fun formatDateTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Unknown"
    val fmt = SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault())
    return fmt.format(Date(timestampMs))
}

fun formatRelativeAge(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs <= 0L) return "Unknown age"
    val diffDays = ((nowMs - timestampMs) / (24L * 60L * 60L * 1000L)).coerceAtLeast(0L)
    return when {
        diffDays == 0L -> "Today"
        diffDays == 1L -> "1 day ago"
        diffDays < 30L -> "$diffDays days ago"
        diffDays < 365L -> "${diffDays / 30L} mo ago"
        else -> "${diffDays / 365L} yr ago"
    }
}
