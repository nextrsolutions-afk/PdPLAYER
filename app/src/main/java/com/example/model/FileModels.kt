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

object MediaSourceClassifier {
    private val recorderFolderNames = setOf(
        "recordings", "voice recordings", "voice recorder",
        "sound recorder", "call recordings", "recorded audio"
    )

    /**
     * Identifies voice-note folders belonging to messaging apps so they can be
     * excluded from the Music library entirely, not just from the recorder tab.
     */
    fun isMessagingAppVoiceNote(fileName: String, filePath: String?): Boolean {
        val name = fileName.lowercase(Locale.ROOT)
        val segments = filePath.orEmpty()
            .replace('\\', '/')
            .lowercase(Locale.ROOT)
            .split('/')
            .filter { it.isNotBlank() }

        val isWhatsApp = segments.any {
            it == "whatsapp" || it == "com.whatsapp"
        }
        val isTelegram = segments.any {
            it == "telegram" || it == "org.telegram.messenger"
        }
        val isMessenger = segments.any {
            it == "messenger" || it == "facebook" ||
                it == "com.facebook.orca" || it == "com.facebook.katana"
        }
        val hasVoiceFolder = segments.any {
            it in setOf(
                "whatsapp voice notes", "voice notes", "voice messages",
                "messenger audio", "telegram audio", "voice"
            )
        }
        // WhatsApp's PTT filename format remains identifiable even when a
        // file was imported and its original source path is no longer available.
        val whatsappPttName = Regex("^ptt-\\d{8}-wa\\d+\\..+$").matches(name)
        val voiceLikeName = name.startsWith("ptt-") ||
            name.startsWith("aud-") ||
            name.contains("voice_message") ||
            name.contains("voice-note") ||
            name.contains("voice_note") ||
            name.contains("audio_message")

        return whatsappPttName ||
            ((isWhatsApp || isTelegram || isMessenger) &&
                (hasVoiceFolder || voiceLikeName))
    }

    fun classificationLabel(fileName: String, filePath: String?): String? {
        if (isMessagingAppVoiceNote(fileName, filePath)) {
            val segments = filePath.orEmpty()
                .replace('\\', '/')
                .lowercase(Locale.ROOT)
                .split('/')
                .filter { it.isNotBlank() }
            return when {
                Regex("^ptt-\\d{8}-wa\\d+\\..+$").matches(fileName.lowercase(Locale.ROOT)) -> "WhatsApp voice note"
                segments.any { it == "whatsapp" || it == "com.whatsapp" } -> "WhatsApp voice note"
                segments.any { it == "telegram" || it == "org.telegram.messenger" } -> "Telegram voice message"
                segments.any { it == "messenger" || it == "com.facebook.orca" } -> "Messenger voice message"
                segments.any { it == "facebook" || it == "com.facebook.katana" } -> "Facebook audio message"
                else -> "Messaging voice note"
            }
        }
        return if (isVoiceRecording(fileName, filePath)) "Device voice recording" else null
    }

    /**
     * Only classify files created by a device recording app.
     * Messaging-app voice notes are received/sent media, not device recordings,
     * and must remain in the normal audio library rather than this section.
     */
    fun isVoiceRecording(fileName: String, filePath: String?): Boolean {
        val name = fileName.lowercase(Locale.ROOT)
        val path = filePath.orEmpty().replace('\\', '/').lowercase(Locale.ROOT)
        val segments = path.split('/').filter { it.isNotBlank() }

        // Explicitly exclude known messaging-app media locations before checking
        // generic names such as "recording_..." or "voice_...".
        val isMessagingAppMedia = segments.any { segment ->
            segment == "whatsapp" ||
                segment == "whatsapp voice notes" ||
                segment == "whatsapp audio" ||
                segment == "telegram" ||
                segment == "telegram audio" ||
                segment == "messenger" ||
                segment == "facebook" ||
                segment == "com.whatsapp" ||
                segment == "com.facebook.orca" ||
                segment == "com.facebook.katana" ||
                segment == "org.telegram.messenger"
        }
        if (isMessagingAppMedia) return false

        if (segments.any { it in recorderFolderNames }) return true
        return name.startsWith("recording_") ||
            name.startsWith("recording-") ||
            name.startsWith("rec_")
    }

    fun sourceFolderLabel(filePath: String?): String? {
        val path = filePath?.replace('\\', '/')?.trimEnd('/') ?: return null
        if (path.isBlank()) return null
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.size < 2) return null
        val folders = segments.dropLast(1)
        val normalized = folders.map { it.lowercase(Locale.ROOT) }
        return when {
            normalized.any { it.contains("vidmate") } -> "VidMate Songs"
            normalized.any { it.contains("snaptube") } -> "Snaptube Downloads"
            normalized.any { it.contains("tubemate") } -> "TubeMate Downloads"
            normalized.any { it == "whatsapp voice notes" || it == "whatsapp audio" } -> "WhatsApp Audio"
            normalized.any { it == "telegram audio" } -> "Telegram Audio"
            normalized.any { it == "messenger" || it == "facebook" } -> "Facebook / Messenger"
            else -> when (folders.last().lowercase(Locale.ROOT)) {
                "download", "downloads" -> "Downloads"
                "music" -> "Music"
                "audio" -> "Audio"
                "bluetooth" -> "Bluetooth"
                else -> folders.last()
            }
        }
    }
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

enum class DiscoveredFilterCategory(val label: String) {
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
    DOWNLOADS("Downloads"),
    RECENTLY_MODIFIED("Recent"),
    LARGE_FILES("Large files"),
    OTHER("Other")
}

object FileTypeRegistry {
    val IMAGE_IN_APP = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
    val IMAGE_ALL = IMAGE_IN_APP + setOf("svg", "ico", "tif", "tiff")

    val PDF_EXTENSIONS = setOf("pdf")
    val WORD_EXTENSIONS = setOf("doc", "docx", "odt", "rtf")
    val EXCEL_EXTENSIONS = setOf("xls", "xlsx", "ods", "csv", "tsv")
    val POWERPOINT_EXTENSIONS = setOf("ppt", "pptx", "odp")
    val TEXT_EXTENSIONS = setOf(
        "txt", "csv", "json", "xml", "log", "md", "srt", "vtt",
        "ini", "yaml", "yml", "properties", "tsv", "conf", "cfg"
    )
    val OFFICE_EXTENSIONS = setOf("doc", "docx", "odt", "xls", "xlsx", "ods", "ppt", "pptx", "odp")
    val DOCUMENT_EXTENSIONS = PDF_EXTENSIONS + setOf("rtf") + TEXT_EXTENSIONS + OFFICE_EXTENSIONS

    val ARCHIVE_IN_APP = setOf("zip")
    val ARCHIVE_ALL = ARCHIVE_IN_APP + setOf("rar", "7z", "tar", "gz", "bz2", "xz", "tgz")

    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot < 0 || dot == name.length - 1) return ""
        return name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun classify(name: String, hintedMime: String? = null): FileTypeInfo {
        val ext = extensionOf(name)
        val mime = mimeTypeFor(ext, hintedMime)
        return when {
            ext in VIDEO_EXTENSIONS -> FileTypeInfo(ext, FileCategory.VIDEO, mime, ViewerCapability.IN_APP_MEDIA)
            ext in AUDIO_EXTENSIONS -> FileTypeInfo(ext, FileCategory.AUDIO, mime, ViewerCapability.IN_APP_MEDIA)
            ext in IMAGE_IN_APP -> FileTypeInfo(ext, FileCategory.IMAGE, mime, ViewerCapability.IN_APP_IMAGE)
            ext in IMAGE_ALL -> FileTypeInfo(ext, FileCategory.IMAGE, mime, ViewerCapability.EXTERNAL_ONLY)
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

    fun matchesFilter(
        entry: FileEntry,
        filter: DiscoveredFilterCategory,
        largeThresholdBytes: Long = DEFAULT_LARGE_FILE_BYTES,
        recentCutoffMs: Long = System.currentTimeMillis() - SEVEN_DAYS_MS
    ): Boolean {
        val ext = extensionOf(entry.name)
        val mod = entry.modifiedAt.takeIf { it > 0L } ?: entry.addedAt
        return when (filter) {
            DiscoveredFilterCategory.ALL -> true
            DiscoveredFilterCategory.VIDEOS -> entry.category == FileCategory.VIDEO
            DiscoveredFilterCategory.IMAGES -> entry.category == FileCategory.IMAGE
            DiscoveredFilterCategory.AUDIO -> entry.category == FileCategory.AUDIO
            DiscoveredFilterCategory.PDF -> ext in PDF_EXTENSIONS || entry.mimeType == "application/pdf"
            DiscoveredFilterCategory.WORD -> ext in WORD_EXTENSIONS
            DiscoveredFilterCategory.EXCEL -> ext in EXCEL_EXTENSIONS
            DiscoveredFilterCategory.POWERPOINT -> ext in POWERPOINT_EXTENSIONS
            DiscoveredFilterCategory.TEXT -> ext in TEXT_EXTENSIONS && ext !in EXCEL_EXTENSIONS
            DiscoveredFilterCategory.ARCHIVES -> entry.category == FileCategory.ARCHIVE
            DiscoveredFilterCategory.APK -> entry.category == FileCategory.APK
            DiscoveredFilterCategory.DOWNLOADS -> entry.isInDownloads
            DiscoveredFilterCategory.RECENTLY_MODIFIED -> mod >= recentCutoffMs
            DiscoveredFilterCategory.LARGE_FILES -> entry.sizeBytes >= largeThresholdBytes
            DiscoveredFilterCategory.OTHER -> entry.category == FileCategory.OTHER
        }
    }

    fun detailedTypeLabel(entry: FileEntry): String {
        val ext = extensionOf(entry.name)
        return when {
            ext in PDF_EXTENSIONS -> "PDF"
            ext in WORD_EXTENSIONS -> "Word"
            ext in EXCEL_EXTENSIONS -> if (ext == "csv") "CSV" else "Excel"
            ext in POWERPOINT_EXTENSIONS -> "PowerPoint"
            ext in TEXT_EXTENSIONS -> "Text"
            else -> entry.category.label
        }
    }

    const val DEFAULT_LARGE_FILE_BYTES = 10L * 1024L * 1024L
    const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L

    fun mimeTypeFor(ext: String, hintedMime: String? = null): String {
        val normalized = ext.lowercase(Locale.ROOT)
        return when (normalized) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "heic", "heif" -> "image/heif"
            "svg" -> "image/svg+xml"
            "pdf" -> "application/pdf"
            "txt", "log", "md", "srt", "vtt", "ini", "yaml", "yml", "properties", "conf", "cfg" -> "text/plain"
            "csv" -> "text/csv"
            "tsv" -> "text/tab-separated-values"
            "json" -> "application/json"
            "xml" -> "application/xml"
            "rtf" -> "application/rtf"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "odt" -> "application/vnd.oasis.opendocument.text"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "odp" -> "application/vnd.oasis.opendocument.presentation"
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
            "gz", "tgz" -> "application/gzip"
            "bz2" -> "application/x-bzip2"
            "xz" -> "application/x-xz"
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
    val playbackBookmarksMs: List<Long> = emptyList(),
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
    val deviceFilePath: String? = null,
    val isInDownloads: Boolean = false
) {
    val isLinkedExternal: Boolean
        get() = !externalUri.isNullOrBlank()

    val isDeviceFile: Boolean
        get() = !deviceFilePath.isNullOrBlank()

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
            playbackBookmarksMs = playbackBookmarksMs,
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
            deviceFilePath = deviceFilePath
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
                playbackBookmarksMs = item.playbackBookmarksMs,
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
                deviceFilePath = item.deviceFilePath
            )
        }
    }
}

@Serializable
data class DeviceFileUserState(
    val favorite: Boolean = false,
    val lastOpenedAt: Long? = null,
    val resumeMs: Long = 0L,
    val playbackBookmarksMs: List<Long> = emptyList(),
    val durationMs: Long = 0L,
    val lastPdfPage: Int = 0,
    val pdfBookmarks: List<Int> = emptyList(),
    val contentHash: String? = null
)

@Serializable
data class DiscoveredFileRecord(
    val canonicalPath: String,
    val name: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val category: FileCategory,
    val mimeType: String,
    val isInDownloads: Boolean = false
)

data class DeviceDirectoryNode(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val childCount: Int? = null,
    val entry: FileEntry? = null,
    val isRestricted: Boolean = false,
    val isReadable: Boolean = true,
    val isWritable: Boolean = true
)

data class DeviceScanProgress(
    val isScanning: Boolean = false,
    val scannedDirectories: Int = 0,
    val discoveredFilesCount: Int = 0,
    val skippedRestrictedCount: Int = 0,
    val unreadableFilesCount: Int = 0,
    val currentDirectory: String = "",
    val isIncremental: Boolean = false,
    val cancelled: Boolean = false,
    val lastCompletedAt: Long? = null,
    val errorMessage: String? = null
)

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
    val duplicateHistory: List<DuplicateScanHistoryEntry> = emptyList(),
    val deviceFileStates: Map<String, DeviceFileUserState> = emptyMap()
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
    val discoveredSharedBytes: Long = 0L,
    val discoveredSharedCount: Int = 0,
    val restrictedAreasCount: Int = 0,
    val recentFiles: List<ScannedFileCandidate> = emptyList(),
    val largestFiles: List<ScannedFileCandidate> = emptyList(),
    val granularCounts: Map<DiscoveredFilterCategory, Pair<Int, Long>> = emptyMap()
) {
    val totalAccessibleBytes: Long
        get() = appPrivateBytes + linkedAccessibleBytes + discoveredSharedBytes + recycleBinBytes

    val osAndOtherAppsBytes: Long
        get() = (deviceUsedBytes - appPrivateBytes - discoveredSharedBytes - recycleBinBytes).coerceAtLeast(0L)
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

fun sortFileEntries(
    entries: List<FileEntry>,
    field: SortField,
    direction: SortDirection
): List<FileEntry> {
    val comparator = when (field) {
        SortField.NAME -> compareBy<FileEntry> { (it.title ?: it.name).lowercase(Locale.ROOT) }
            .thenBy { it.name.lowercase(Locale.ROOT) }
        SortField.DATE_MODIFIED -> compareBy<FileEntry> {
            it.modifiedAt.takeIf { m -> m > 0L } ?: it.addedAt
        }.thenBy { it.name.lowercase(Locale.ROOT) }
        SortField.SIZE -> compareBy<FileEntry> { it.sizeBytes }
            .thenBy { it.name.lowercase(Locale.ROOT) }
        SortField.TYPE -> compareBy<FileEntry> { FileTypeRegistry.detailedTypeLabel(it).lowercase(Locale.ROOT) }
            .thenBy { FileTypeRegistry.extensionOf(it.name) }
            .thenBy { it.name.lowercase(Locale.ROOT) }
    }
    val sorted = entries.sortedWith(comparator)
    return if (direction == SortDirection.DESC) sorted.reversed() else sorted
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
