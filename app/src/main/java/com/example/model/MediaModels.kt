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

val MEDIA_EXTENSIONS = VIDEO_EXTENSIONS + AUDIO_EXTENSIONS

@Serializable
enum class MediaKind {
    VIDEO,
    AUDIO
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

@Serializable
data class MediaItem(
    val id: String,
    val name: String,
    val storedName: String,
    val kind: MediaKind,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val folderId: String = ROOT_FOLDER_ID,
    val favorite: Boolean = false,
    val lastPlayedAt: Long? = null,
    val resumeMs: Long = 0L,
    val addedAt: Long = 0L,
    val externalUri: String? = null,
    val sourceTreeUri: String? = null,
    val contentHash: String? = null
) {
    val isLinkedExternal: Boolean
        get() = !externalUri.isNullOrBlank()
}

@Serializable
data class LibraryFolder(
    val id: String,
    val name: String,
    val parentId: String? = null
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
