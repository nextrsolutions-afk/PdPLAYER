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
    val playbackBookmarksMs: List<Long> = emptyList(),
    val addedAt: Long = 0L,
    val externalUri: String? = null,
    val sourceTreeUri: String? = null,
    val contentHash: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val mimeType: String? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val deviceFilePath: String? = null
) {
    val isLinkedExternal: Boolean
        get() = !externalUri.isNullOrBlank()

    val isDeviceFile: Boolean
        get() = !deviceFilePath.isNullOrBlank()

    val displayTitle: String
        get() = title?.takeIf { it.isNotBlank() } ?: name

    val resolutionLabel: String?
        get() = if (videoWidth > 0 && videoHeight > 0) "${videoWidth}×${videoHeight}" else null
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

enum class FileLayoutMode(val label: String) {
    LIST("List"),
    GRID("Grid")
}

enum class MediaFilter(val label: String) {
    ALL("All"),
    FAVORITES("Favorites"),
    RECENT("Played"),
    LOCAL("In-app"),
    DEVICE("Device"),
    EXTERNAL("Linked")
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

enum class AspectRatioMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    STRETCH("Stretch")
}

enum class SubtitleSize(val label: String, val scale: Float) {
    SMALL("Small", 0.85f),
    MEDIUM("Medium", 1.0f),
    LARGE("Large", 1.25f)
}

enum class SubtitlePosition(val label: String) {
    BOTTOM("Bottom"),
    MIDDLE("Middle"),
    TOP("Top")
}

enum class SubtitleStyle(val label: String) {
    BOX("Dark box"),
    HIGH_CONTRAST("High contrast"),
    OUTLINE("Clean text")
}

data class UserPreferences(
    val defaultSort: MediaSort = MediaSort.NAME,
    val defaultLayout: FileLayoutMode = FileLayoutMode.LIST,
    val defaultSpeed: Float = 1.0f,
    val autoResume: Boolean = true,
    val autoPlayNext: Boolean = true,
    val backgroundAudioEnabled: Boolean = true,
    val thumbnailsEnabled: Boolean = true,
    val skipDuplicatesOnImport: Boolean = true,
    val autoSyncLinkedFolders: Boolean = false,
    val confirmBeforeDelete: Boolean = true,
    val subtitleSize: SubtitleSize = SubtitleSize.MEDIUM,
    val subtitlePosition: SubtitlePosition = SubtitlePosition.BOTTOM,
    val subtitleStyle: SubtitleStyle = SubtitleStyle.BOX
)

data class ImportIssue(
    val fileName: String,
    val message: String
)

data class ImportSummary(
    val importedCount: Int,
    val skippedDuplicates: Int,
    val issues: List<ImportIssue>,
    val cancelled: Boolean = false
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
