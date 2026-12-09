package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.ui.unit.dp
import com.example.data.LibraryState
import com.example.model.FileEntry
import com.example.model.ScannedFileCandidate
import com.example.model.formatBytes
import com.example.model.formatRelativeAge
import com.example.ui.OldMediaUiState
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.MoveToFolderDialog
import com.example.ui.theme.JetBrainsMonoFamily

private val AGE_FILTERS = listOf(
    30 to "> 30 days",
    90 to "> 90 days",
    180 to "> 6 months",
    365 to "> 1 year",
    0 to "All dated media"
)

@Composable
fun OldMediaScreen(
    state: OldMediaUiState,
    libraryState: LibraryState,
    loadThumbnail: suspend (ScannedFileCandidate) -> Bitmap?,
    onScan: (Int) -> Unit,
    onOpenCandidate: (FileEntry) -> Unit,
    onMoveSelected: (Set<String>, String) -> Unit,
    onDeleteSelected: (Set<String>) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sortBySize by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onScan(state.minAgeDays)
    }

    val sortedResults = remember(state.results, sortBySize) {
        if (sortBySize) state.results.sortedByDescending { it.sizeBytes }
        else state.results.sortedBy { it.modifiedAt }
    }

    val manageableIds = remember(selectedIds, sortedResults) {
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
    val hasDeviceSelection = remember(manageableIds) {
        manageableIds.any { it.startsWith("dev_") }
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
                    text = if (selectedIds.isNotEmpty()) "${selectedIds.size} selected" else "Old media",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${sortedResults.size} files · ${formatBytes(sortedResults.sumOf { it.sizeBytes })}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (manageableIds.isNotEmpty()) {
                if (movableLibraryIds.isNotEmpty()) {
                    IconButton(onClick = { showMoveDialog = true }) {
                        Icon(Icons.Filled.DriveFileMove, contentDescription = "Move selected")
                    }
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete selected", tint = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (state.isLoading) {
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Media files are ordered using real modification timestamps. Older files may still be important—review before moving or recycling.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AGE_FILTERS.forEach { (days, label) ->
                            FilterChip(
                                selected = state.minAgeDays == days,
                                onClick = {
                                    selectedIds = emptySet()
                                    onScan(days)
                                },
                                label = { Text(label) }
                            )
                        }
                        FilterChip(
                            selected = sortBySize,
                            onClick = { sortBySize = !sortBySize },
                            label = { Text(if (sortBySize) "Sorted: Size" else "Sorted: Oldest") }
                        )
                    }
                }

                if (!state.isLoading && sortedResults.isEmpty()) {
                    item {
                        Text(
                            text = "No accessible media files older than the selected threshold.",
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
                            extraBadge = formatRelativeAge(cand.modifiedAt),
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
                "Delete ${manageableIds.size} selected media file(s)?"
            } else {
                "Move ${manageableIds.size} media file(s) to Recycle Bin?"
            },
            message = if (hasDeviceSelection) {
                "Shared device files are permanently deleted from storage. App-owned copies move to the Recycle Bin."
            } else {
                "App-owned copies move to the Recycle Bin where you can restore them anytime."
            },
            confirmLabel = if (hasDeviceSelection) "Delete" else "Move to Bin",
            isDestructive = true,
            onCancel = { showDeleteConfirm = false },
            onConfirm = {
                showDeleteConfirm = false
                onDeleteSelected(manageableIds)
                selectedIds = emptySet()
            }
        )
    }
}
