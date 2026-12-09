package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LibraryState
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.ScannedFileCandidate
import com.example.model.formatBytes
import com.example.model.formatDateShort
import com.example.ui.LargeFilesUiState
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.components.fileCategoryIcon
import com.example.ui.theme.JetBrainsMonoFamily

private val LARGE_FILE_THRESHOLDS = listOf(
    1L * 1024L * 1024L to "> 1 MB",
    10L * 1024L * 1024L to "> 10 MB",
    50L * 1024L * 1024L to "> 50 MB",
    100L * 1024L * 1024L to "> 100 MB"
)

@Composable
fun LargeFilesScreen(
    state: LargeFilesUiState,
    libraryState: LibraryState,
    loadThumbnail: suspend (ScannedFileCandidate) -> Bitmap?,
    onScan: (Long, FileCategory?) -> Unit,
    onOpenCandidate: (FileEntry) -> Unit,
    onMoveSelected: (Set<String>, String) -> Unit,
    onDeleteSelected: (Set<String>) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sortAsc by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onScan(state.minSizeBytes, state.categoryFilter)
    }

    val sortedResults = remember(state.results, sortAsc) {
        if (sortAsc) state.results.sortedBy { it.sizeBytes }
        else state.results.sortedByDescending { it.sizeBytes }
    }

    val manageableSelectedIds = remember(selectedIds, sortedResults) {
        sortedResults.filter { it.id in selectedIds }
            .map { it.libraryFileId ?: it.id }
            .toSet()
    }
    val movableLibraryIds = remember(selectedIds, sortedResults) {
        sortedResults.filter { it.id in selectedIds }
            .mapNotNull { it.libraryFileId }
            .filterNot { it.startsWith("dev_") }
            .toSet()
    }
    val hasDeviceSelection = remember(manageableSelectedIds) {
        manageableSelectedIds.any { it.startsWith("dev_") }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (selectedIds.isNotEmpty()) "${selectedIds.size} selected" else "Large files",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${sortedResults.size} files · ${formatBytes(sortedResults.sumOf { it.sizeBytes })}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (manageableSelectedIds.isNotEmpty()) {
                if (movableLibraryIds.isNotEmpty()) {
                    IconButton(onClick = { showMoveDialog = true }) {
                        Icon(Icons.Filled.DriveFileMove, contentDescription = "Move selected")
                    }
                }
                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.testTag("tool_delete_selected_button")
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete selected", tint = MaterialTheme.colorScheme.error)
                }
            } else {
                IconButton(onClick = { onScan(state.minSizeBytes, state.categoryFilter) }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Rescan")
                }
            }
        }

        if (state.isScanning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LARGE_FILE_THRESHOLDS.forEach { (bytes, label) ->
                            FilterChip(
                                selected = state.minSizeBytes == bytes,
                                onClick = {
                                    selectedIds = emptySet()
                                    onScan(bytes, state.categoryFilter)
                                },
                                label = { Text(label) }
                            )
                        }
                        FilterChip(
                            selected = sortAsc,
                            onClick = { sortAsc = !sortAsc },
                            label = { Text(if (sortAsc) "Smallest first" else "Largest first") }
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.categoryFilter == null,
                            onClick = { onScan(state.minSizeBytes, null) },
                            label = { Text("All types") }
                        )
                        FileCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = state.categoryFilter == cat,
                                onClick = { onScan(state.minSizeBytes, cat) },
                                label = { Text(cat.label) }
                            )
                        }
                    }
                }

                if (!state.isScanning && sortedResults.isEmpty()) {
                    item {
                        Text(
                            text = "No accessible files match this size threshold.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                } else {
                    items(sortedResults, key = { it.id }) { cand ->
                        val isSelected = cand.id in selectedIds
                        CandidateFileRow(
                            candidate = cand,
                            selected = isSelected,
                            loadThumbnail = loadThumbnail,
                            onToggleSelect = {
                                selectedIds = if (isSelected) selectedIds - cand.id else selectedIds + cand.id
                            },
                            onOpen = {
                                val entry = libraryState.allAccessibleFiles.find {
                                    it.id == cand.libraryFileId ||
                                        it.id == cand.id ||
                                        (cand.localFilePath != null && it.deviceFilePath == cand.localFilePath)
                                }
                                if (entry != null) {
                                    onOpenCandidate(entry)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showMoveDialog && movableLibraryIds.isNotEmpty()) {
        MoveToFolderDialog(
            folders = libraryState.folders,
            folderPathProvider = { libraryState.folderPath(it) },
            onCancel = { showMoveDialog = false },
            onSelect = { folderId ->
                showMoveDialog = false
                onMoveSelected(movableLibraryIds, folderId)
                selectedIds = emptySet()
            }
        )
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            title = if (hasDeviceSelection) {
                "Delete ${manageableSelectedIds.size} selected large file(s)?"
            } else {
                "Move ${manageableSelectedIds.size} large file(s) to Recycle Bin?"
            },
            message = if (hasDeviceSelection) {
                "Shared device files are permanently deleted from storage. App-owned copies move to the Recycle Bin."
            } else {
                "App-owned copies move to the Recycle Bin where you can restore or permanently delete them. External links are unlinked without deleting originals."
            },
            isDestructive = true,
            confirmLabel = if (hasDeviceSelection) "Delete" else "Move to Bin",
            onCancel = { showDeleteConfirm = false },
            onConfirm = {
                showDeleteConfirm = false
                onDeleteSelected(manageableSelectedIds)
                selectedIds = emptySet()
            }
        )
    }
}

@Composable
fun CandidateFileRow(
    candidate: ScannedFileCandidate,
    selected: Boolean,
    loadThumbnail: suspend (ScannedFileCandidate) -> Bitmap?,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    extraBadge: String? = null
) {
    var bmp by remember(candidate.id, candidate.modifiedAt) { mutableStateOf<Bitmap?>(null) }
    val supportsThumb = candidate.category == FileCategory.IMAGE ||
        candidate.category == FileCategory.VIDEO ||
        candidate.mimeType == "application/pdf"

    LaunchedEffect(candidate.id, candidate.modifiedAt) {
        if (supportsThumb) bmp = loadThumbnail(candidate)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surface
            )
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp!!.asImageBitmap(),
                    contentDescription = candidate.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = fileCategoryIcon(candidate.category, candidate.name),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = candidate.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildString {
                append(formatBytes(candidate.sizeBytes))
                append(" · ")
                append(formatDateShort(candidate.modifiedAt))
                append(" · ")
                append(candidate.locationLabel)
                if (!extraBadge.isNullOrBlank()) {
                    append(" · ")
                    append(extraBadge)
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
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onToggleSelect)
                .testTag("candidate_select_${candidate.id}"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background)
                    .border(1.5.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
