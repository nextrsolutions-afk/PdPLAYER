package com.example.model

import kotlinx.serialization.Serializable
import java.util.Locale

const val ROOT_FOLDER_ID = "library-root"

val VIDEO_EXTENSIONS = setOf(
    "avi", "m4v", "mkv", "mov", "mp4", "mpeg", "mpg", "ts", "webm", "3gp"
)

val AUDIO_EXTENSIONS = setOf(
    "aac", "aiff", "flac", "m4a", "mp3", "oga", "ogg", "opus", "wav", "wma"
)

val IMAGE_EXTENSIONS = setOf(
    "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "svg"
)

val DOCUMENT_EXTENSIONS = setOf(
    "pdf", "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "rtf", "epub", "srt", "vtt", "json", "xml"
)

val INSTALLATION_EXTENSIONS = setOf(
    "apk", "apks", "xapk", "aab"
)

val COMPRESSED_EXTENSIONS = setOf(
    "zip", "rar", "7z", "tar", "gz", "bz2", "xz"
)

val MEDIA_EXTENSIONS = VIDEO_EXTENSIONS + AUDIO_EXTENSIONS

@Serializable
enum class MediaKind {
    VIDEO,
    AUDIO
}

@Serializable
enum class FileCategory(val label: String) {
    IMAGES("Images"),
    AUDIO("Audio"),
    VIDEOS("Videos"),
    DOCUMENTS("Documents"),
    INSTALLATION("Installation files"),
    COMPRESSED("Compressed files"),
    OTHER("Other files")
}

fun mediaKindForName(name: String): MediaKind? {
    val dot = name.lastIndexOf('.')
    if (dot < 0 || dot == name.length - 1) return null
    val ext = name.substring(dot + 1).lowercase(Locale.ROOT)
    return when {
        ext in VIDEO_EXTENSIONS -> MediaKind.VIDEO
        ext in AUDIO_EXTENSIONS -> MediaKind.AUDIO
        else -> null
    }
}

fun fileCategoryForName(name: String): FileCategory {
    val dot = name.lastIndexOf('.')
    if (dot < 0 || dot == name.length - 1) return FileCategory.OTHER
    val ext = name.substring(dot + 1).lowercase(Locale.ROOT)
    return when {
        ext in IMAGE_EXTENSIONS -> FileCategory.IMAGES
        ext in AUDIO_EXTENSIONS -> FileCategory.AUDIO
        ext in VIDEO_EXTENSIONS -> FileCategory.VIDEOS
        ext in DOCUMENT_EXTENSIONS -> FileCategory.DOCUMENTS
        ext in INSTALLATION_EXTENSIONS -> FileCategory.INSTALLATION
        ext in COMPRESSED_EXTENSIONS -> FileCategory.COMPRESSED
        else -> FileCategory.OTHER
    }
}

@Serializable
data class MediaItem(
    val id: String,
    val name: String,
    val storedName: String,
    val kind: MediaKind? = null,
    val category: FileCategory = fileCategoryForName(name),
    val mimeType: String? = null,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val folderId: String = ROOT_FOLDER_ID,
    val favorite: Boolean = false,
    val lastPlayedAt: Long? = null,
    val resumeMs: Long = 0L,
    val addedAt: Long = 0L,
    val externalUri: String? = null,
    val sourceTreeUri: String? = null,
    val contentHash: String? = null,
    val thumbnailPath: String? = null,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val originalFolderId: String? = null
) {
    val isLinkedExternal: Boolean
        get() = !externalUri.isNullOrBlank()

    val isPlayableMedia: Boolean
        get() = kind == MediaKind.VIDEO || kind == MediaKind.AUDIO
}

@Serializable
data class LibraryFolder(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val createdAt: Long = 0L
)

@Serializable
data class SavedPlaylist(
    val id: String,
    val name: String,
    val itemIds: List<String> = emptyList(),
    val createdAt: Long = 0L
)

@Serializable
data class LinkedFolder(
    val uri: String,
    val displayName: String,
    val folderId: String,
    val addedAt: Long = 0L,
    val lastSyncedAt: Long? = null,
    val permissionLost: Boolean = false
)

@Serializable
data class StorageScanRecord(
    val id: Long = 0L,
    val scannedAt: Long,
    val sourceLabel: String,
    val filesFound: Int,
    val totalBytes: Long,
    val status: String
)

data class CategoryStats(
    val category: FileCategory,
    val count: Int = 0,
    val totalBytes: Long = 0L
)

data class DeviceStorageInfo(
    val totalBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val libraryPrivateBytes: Long = 0L,
    val trashBytes: Long = 0L,
    val categoryStats: List<CategoryStats> = emptyList()
) {
    val usedPercent: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Serializable
data class PersistedLibraryPayload(
    val items: List<MediaItem> = emptyList(),
    val folders: List<LibraryFolder> = emptyList(),
    val playlists: List<SavedPlaylist> = emptyList(),
    val linkedFolders: List<LinkedFolder> = emptyList()
)

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

enum class MediaSort(val label: String) {
    NAME("Name"),
    ADDED("Recently added"),
    SIZE("Largest first")
}

enum class FileView(val label: String) {
    ALL("All files"),
    FOLDERS("Folders"),
    RECENT("Recent"),
    FAVORITES("Favorites"),
    PLAYLISTS("Playlists")
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

data class ImportIssue(
    val fileName: String,
    val message: String
)

data class ImportSummary(
    val importedCount: Int,
    val skippedDuplicates: Int,
    val issues: List<ImportIssue>
)

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    do {
        value /= 1024.0
        unit++
    } while (value >= 1024.0 && unit < units.lastIndex)
    return if (value >= 100.0) {
        String.format(Locale.US, "%.0f %s", value, units[unit])
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unit])
    }
}

fun formatDuration(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
