package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.RecycleBinEntry
import com.example.model.formatBytes
import com.example.model.formatDateTime
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.fileCategoryIcon
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun RecycleBinScreen(
    entries: List<RecycleBinEntry>,
    onRestore: (Set<String>) -> Unit,
    onDeletePermanently: (Set<String>) -> Unit,
    onEmptyBin: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmPermanent by remember { mutableStateOf<Set<String>?>(null) }
    var detailEntry by remember { mutableStateOf<RecycleBinEntry?>(null) }

    val totalBytes = remember(entries) { entries.sumOf { it.entry.sizeBytes } }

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
                    text = if (selected.isNotEmpty()) "${selected.size} selected" else "Recycle Bin",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${entries.size} items · ${formatBytes(totalBytes)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected.isNotEmpty()) {
                IconButton(onClick = {
                    onRestore(selected)
                    selected = emptySet()
                }) {
                    Icon(Icons.Filled.Restore, contentDescription = "Restore selected", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = { confirmPermanent = selected }) {
                    Icon(Icons.Filled.DeleteForever, contentDescription = "Delete permanently", tint = MaterialTheme.colorScheme.error)
                }
            } else if (entries.isNotEmpty()) {
                TextButton(
                    onClick = { confirmEmpty = true },
                    modifier = Modifier.testTag("empty_recycle_bin_button")
                ) {
                    Text("Empty", color = MaterialTheme.colorScheme.error)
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
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "PD PLAYER Recycle Bin manages files deleted from this app's local library. System Trash and third-party SAF storage providers follow Android OS rules.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (entries.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(52.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Recycle Bin is empty",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "Soft-deleted library files appear here so you can restore them anytime.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(entries, key = { it.id }) { rec ->
                        val isSelected = rec.id in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.surface
                                )
                                .border(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(16.dp)
                                )
                                .clickable { detailEntry = rec }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .clickable {
                                        selected = if (isSelected) selected - rec.id else selected + rec.id
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                                } else {
                                    Icon(
                                        imageVector = fileCategoryIcon(rec.entry.category, rec.entry.name),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rec.entry.name,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatBytes(rec.entry.sizeBytes)} · From: ${rec.originalFolderPath}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Deleted ${formatDateTime(rec.deletedAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onRestore(setOf(rec.id)) },
                                modifier = Modifier.testTag("restore_recycle_${rec.id}")
                            ) {
                                Icon(Icons.Filled.Restore, contentDescription = "Restore", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(
                                onClick = { confirmPermanent = setOf(rec.id) }
                            ) {
                                Icon(Icons.Filled.DeleteForever, contentDescription = "Delete permanently", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmEmpty) {
        ConfirmDialog(
            title = "Empty Recycle Bin?",
            message = "All ${entries.size} item(s) (${formatBytes(totalBytes)}) will be permanently erased and cannot be recovered.",
            confirmLabel = "Empty Bin",
            isDestructive = true,
            onCancel = { confirmEmpty = false },
            onConfirm = {
                confirmEmpty = false
                onEmptyBin()
                selected = emptySet()
            }
        )
    }

    confirmPermanent?.let { ids ->
        ConfirmDialog(
            title = "Permanently delete ${ids.size} item(s)?",
            message = "These files will be permanently erased from storage and cannot be restored.",
            confirmLabel = "Delete permanently",
            isDestructive = true,
            onCancel = { confirmPermanent = null },
            onConfirm = {
                confirmPermanent = null
                onDeletePermanently(ids)
                selected = emptySet()
            }
        )
    }

    detailEntry?.let { rec ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { detailEntry = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(rec.entry.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Original location: ${rec.originalFolderPath}", style = MaterialTheme.typography.bodyMedium)
                    Text("Size: ${formatBytes(rec.entry.sizeBytes)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Deleted at: ${formatDateTime(rec.deletedAt)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Category: ${rec.entry.category.label}", style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        detailEntry = null
                        onRestore(setOf(rec.id))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { detailEntry = null }) { Text("Close") }
            }
        )
    }
}
