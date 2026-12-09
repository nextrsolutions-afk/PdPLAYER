package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.LibraryState
import com.example.model.DuplicateScanHistoryEntry
import com.example.model.FileEntry
import com.example.model.ScannedFileCandidate
import com.example.model.formatBytes
import com.example.model.formatDateTime
import com.example.ui.DuplicatesUiState
import com.example.ui.components.ConfirmDialog
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun DuplicatesScreen(
    state: DuplicatesUiState,
    libraryState: LibraryState,
    history: List<DuplicateScanHistoryEntry>,
    loadThumbnail: suspend (ScannedFileCandidate) -> Bitmap?,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit,
    onOpenCandidate: (FileEntry) -> Unit,
    onDeleteSelectedCopies: (Set<String>) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showConfirmDelete by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }

    val allCopiesSelectedWarning = remember(state.groups, selectedIds) {
        state.groups.any { group ->
            group.files.isNotEmpty() && group.files.all { it.id in selectedIds }
        }
    }

    val manageableIds = remember(state.groups, selectedIds) {
        state.groups.flatMap { it.files }
            .filter { it.id in selectedIds }
            .map { it.libraryFileId ?: it.id }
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
                    text = "Duplicate files",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (state.hasScanned) {
                    val reclaimable = state.groups.sumOf { it.reclaimableBytes }
                    Text(
                        text = "${state.groups.size} groups · ${formatBytes(reclaimable)} potential savings",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = { showHistoryDialog = true }) {
                Icon(Icons.Filled.History, contentDescription = "Scan history")
            }
            if (manageableIds.isNotEmpty()) {
                IconButton(onClick = { showConfirmDelete = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove selected duplicates", tint = MaterialTheme.colorScheme.error)
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Cryptographic duplicate verification",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Files are grouped by exact byte size first, then verified using incremental SHA-256 content hashes. Copies are never deleted automatically—you choose which copy to remove.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (state.progress.isScanning) {
                            val prog = state.progress
                            val fraction = if (prog.totalCount > 0) {
                                (prog.processedCount.toFloat() / prog.totalCount.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "${prog.phaseLabel} (${prog.processedCount}/${prog.totalCount}) ${prog.currentFileName}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onCancelScan,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Filled.Cancel, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cancel scan")
                            }
                        } else {
                            Button(
                                onClick = {
                                    selectedIds = emptySet()
                                    onStartScan()
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("start_duplicate_scan_button")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (state.hasScanned) "Run incremental scan" else "Scan for duplicates")
                            }
                        }
                    }
                }

                if (allCopiesSelectedWarning) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Warning: Every copy in at least one duplicate group is selected. Uncheck one copy if you want to retain it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                if (state.hasScanned && !state.progress.isScanning && state.groups.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "No duplicate content found",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "Files with identical names but different contents are safely kept separate.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                items(state.groups, key = { "${it.sizeBytes}_${it.sha256}" }) { group ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${group.files.size} identical copies · ${formatBytes(group.sizeBytes)} each",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "SHA-256 ${group.sha256.take(10)}…",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        group.files.forEach { cand ->
                            val checked = cand.id in selectedIds
                            CandidateFileRow(
                                candidate = cand,
                                selected = checked,
                                loadThumbnail = loadThumbnail,
                                onToggleSelect = {
                                    selectedIds = if (checked) selectedIds - cand.id else selectedIds + cand.id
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
    }

    if (showConfirmDelete) {
        ConfirmDialog(
            title = if (hasDeviceSelection) {
                "Delete ${manageableIds.size} selected copy/copies?"
            } else {
                "Move ${manageableIds.size} selected copy/copies to Recycle Bin?"
            },
            message = buildString {
                if (allCopiesSelectedWarning) {
                    append("You selected ALL copies in one or more groups. ")
                }
                if (hasDeviceSelection) {
                    append("Shared device copies are permanently deleted from storage. App-owned copies move to the Recycle Bin.")
                } else {
                    append("Selected copies will move to PD PLAYER's Recycle Bin.")
                }
            },
            confirmLabel = if (hasDeviceSelection) "Delete" else "Move to Bin",
            isDestructive = true,
            onCancel = { showConfirmDelete = false },
            onConfirm = {
                showConfirmDelete = false
                onDeleteSelectedCopies(manageableIds)
                selectedIds = emptySet()
            }
        )
    }

    if (showHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Duplicate scan history") },
            text = {
                if (history.isEmpty()) {
                    Text("No completed scans recorded yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        history.take(8).forEach { h ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.background)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = formatDateTime(h.scannedAt),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "${h.filesScanned} files · ${h.duplicateGroupCount} groups · ${formatBytes(h.reclaimableBytes)} reclaimable",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistoryDialog = false }) { Text("Close") }
            }
        )
    }
}
