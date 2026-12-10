package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.MediaSourceClassifier
import com.example.model.formatBytes
import com.example.model.formatDateShort
import com.example.model.formatDuration
import com.example.ui.theme.JetBrainsMonoFamily

enum class FileTileAction(val label: String) {
    DETAILS("File info"),
    SHARE("Share"),
    RENAME("Rename"),
    COPY("Copy to folder"),
    MOVE("Move to folder"),
    DUPLICATE("Make a copy"),
    COMPRESS_ZIP("Compress to ZIP"),
    ADD_TO_PLAYLIST("Add to playlist"),
    DELETE("Move to Recycle Bin")
}

@Composable
fun fileCategoryIcon(category: FileCategory, fileName: String): ImageVector {
    val ext = FileTypeRegistry.extensionOf(fileName)
    return when {
        ext == "pdf" -> Icons.Filled.PictureAsPdf
        category == FileCategory.IMAGE -> Icons.Filled.Image
        category == FileCategory.VIDEO -> Icons.Filled.PlayArrow
        category == FileCategory.AUDIO -> Icons.Filled.GraphicEq
        category == FileCategory.DOCUMENT -> Icons.Filled.Description
        category == FileCategory.ARCHIVE -> Icons.Filled.FolderZip
        category == FileCategory.APK -> Icons.Filled.Android
        else -> Icons.Filled.InsertDriveFile
    }
}

@Composable
fun FileThumbnailBox(
    entry: FileEntry,
    loadThumbnail: suspend (FileEntry) -> Bitmap?,
    modifier: Modifier = Modifier
) {
    var thumb by remember(entry.id, entry.modifiedAt) { mutableStateOf<Bitmap?>(null) }
    val supportsThumb = entry.category == FileCategory.IMAGE ||
        entry.category == FileCategory.VIDEO ||
        entry.mimeType == "application/pdf"

    LaunchedEffect(entry.id, entry.modifiedAt) {
        if (supportsThumb) {
            thumb = loadThumbnail(entry)
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        val bmp = thumb
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = entry.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (entry.category == FileCategory.VIDEO) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        } else {
            Icon(
                imageVector = fileCategoryIcon(entry.category, entry.name),
                contentDescription = entry.category.label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileEntryListTile(
    entry: FileEntry,
    loadThumbnail: suspend (FileEntry) -> Bitmap?,
    onTap: () -> Unit,
    onFavorite: () -> Unit,
    onMenuAction: (FileTileAction) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    selected: Boolean = false,
    selectionMode: Boolean = false
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val rowBackground = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(rowBackground)
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                shape = RoundedCornerShape(16.dp)
            )
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("file_entry_tile_${entry.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.background
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(14.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        } else {
            FileThumbnailBox(
                entry = entry,
                loadThumbnail = loadThumbnail,
                modifier = Modifier.size(46.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val ext = FileTypeRegistry.extensionOf(entry.name).uppercase()
            val meta = buildString {
                if (ext.isNotEmpty()) append(ext) else append(entry.category.label)
                append(" · ")
                append(formatBytes(entry.sizeBytes))
                if (entry.durationMs > 0L) {
                    append(" · ")
                    append(formatDuration(entry.durationMs))
                } else if (entry.modifiedAt > 0L) {
                    append(" · ")
                    append(formatDateShort(entry.modifiedAt))
                }
                if (entry.isLinkedExternal) {
                    append(" · Linked")
                } else if (entry.isDeviceFile) {
                    append(if (entry.isInDownloads) " · Downloads" else " · Device")
                }
                if (entry.category == FileCategory.AUDIO &&
                    MediaSourceClassifier.isVoiceRecording(entry.name, entry.deviceFilePath)
                ) {
                    append(" · Voice recording")
                }
                MediaSourceClassifier.sourceFolderLabel(entry.deviceFilePath)?.let { source ->
                    append(" · Source: ")
                    append(source)
                }
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!selectionMode) {
            IconButton(
                onClick = onFavorite,
                modifier = Modifier.testTag("file_favorite_button_${entry.id}")
            ) {
                Icon(
                    imageVector = if (entry.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (entry.favorite) "Remove from favorites" else "Add to favorites",
                    tint = if (entry.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("file_menu_button_${entry.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "File actions",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    FileTileAction.entries.forEach { action ->
                        if (action == FileTileAction.DUPLICATE && (entry.isLinkedExternal || entry.isDeviceFile)) return@forEach
                        if (action == FileTileAction.ADD_TO_PLAYLIST && entry.mediaKindOrNull == null) return@forEach
                        val label = when {
                            action == FileTileAction.DELETE && entry.isLinkedExternal -> "Unlink / Remove"
                            action == FileTileAction.DELETE && entry.isDeviceFile -> "Delete permanently"
                            action == FileTileAction.COPY && entry.isDeviceFile -> "Copy to App Library"
                            else -> action.label
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    color = if (action == FileTileAction.DELETE) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onMenuAction(action)
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileEntryGridTile(
    entry: FileEntry,
    loadThumbnail: suspend (FileEntry) -> Bitmap?,
    onTap: () -> Unit,
    onMenuAction: (FileTileAction) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    selected: Boolean = false,
    selectionMode: Boolean = false
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surface
            )
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(18.dp)
            )
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .padding(10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.25f)
        ) {
            FileThumbnailBox(
                entry = entry,
                loadThumbnail = loadThumbnail,
                modifier = Modifier.fillMaxSize()
            )
            if (selectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(24.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        )
                        .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Actions",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        FileTileAction.entries.forEach { action ->
                            if (action == FileTileAction.DUPLICATE && (entry.isLinkedExternal || entry.isDeviceFile)) return@forEach
                            if (action == FileTileAction.ADD_TO_PLAYLIST && entry.mediaKindOrNull == null) return@forEach
                            val label = when {
                                action == FileTileAction.DELETE && entry.isLinkedExternal -> "Unlink / Remove"
                                action == FileTileAction.DELETE && entry.isDeviceFile -> "Delete permanently"
                                action == FileTileAction.COPY && entry.isDeviceFile -> "Copy to App Library"
                                else -> action.label
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = label,
                                        color = if (action == FileTileAction.DELETE) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onMenuAction(action)
                                }
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = entry.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val gridMeta = buildString {
            append(formatBytes(entry.sizeBytes))
            if (entry.category == FileCategory.AUDIO &&
                MediaSourceClassifier.isVoiceRecording(entry.name, entry.deviceFilePath)
            ) append(" · Voice recording")
            MediaSourceClassifier.sourceFolderLabel(entry.deviceFilePath)?.let {
                append(" · Source: ")
                append(it)
            }
        }
        Text(
            text = gridMeta,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2
        )
    }
}
