package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SafDocumentNode
import com.example.model.formatBytes
import com.example.model.formatDateShort
import com.example.ui.SafBrowserUiState
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.TextPromptDialog
import com.example.ui.components.fileCategoryIcon
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun SafBrowserScreen(
    state: SafBrowserUiState,
    onNavigateInto: (SafDocumentNode) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onRefresh: () -> Unit,
    onCreateSubfolder: (String) -> Unit,
    onRenameNode: (SafDocumentNode, String) -> Unit,
    onDeleteNode: (SafDocumentNode) -> Unit,
    onImportToLibrary: (Uri) -> Unit,
    onClose: () -> Unit,
    onOpenNode: (SafDocumentNode) -> Unit = { onImportToLibrary(Uri.parse(it.uriString)) }
) {
    BackHandler {
        if (state.breadcrumbs.size > 1) {
            onNavigateBreadcrumb(state.breadcrumbs.lastIndex - 1)
        } else {
            onClose()
        }
    }

    var showNewFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SafDocumentNode?>(null) }
    var deleteTarget by remember { mutableStateOf<SafDocumentNode?>(null) }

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
            IconButton(onClick = {
                if (state.breadcrumbs.size > 1) {
                    onNavigateBreadcrumb(state.breadcrumbs.lastIndex - 1)
                } else {
                    onClose()
                }
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.breadcrumbs.lastOrNull()?.label ?: "External folder",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Storage Access Framework · Direct tree",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.canCreateSubfolder) {
                IconButton(onClick = { showNewFolder = true }) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = "New subfolder")
                }
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
            }
        }

        if (state.breadcrumbs.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.breadcrumbs.forEachIndexed { idx, crumb ->
                    if (idx > 0) {
                        Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    val isLast = idx == state.breadcrumbs.lastIndex
                    Text(
                        text = crumb.label,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                            textDecoration = if (!isLast) TextDecoration.Underline else TextDecoration.None
                        ),
                        color = if (isLast) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clickable { onNavigateBreadcrumb(idx) }
                            .padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            when {
                state.isLoading -> {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                state.error != null -> {
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp)
                    )
                }
                state.nodes.isEmpty() -> {
                    Text(
                        text = "This folder is empty.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .widthIn(max = 840.dp)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.nodes, key = { it.uriString }) { node ->
                            var menuExpanded by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                                    .clickable {
                                        if (node.isDirectory) onNavigateInto(node)
                                        else onOpenNode(node)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (node.isDirectory) Icons.Filled.Folder
                                        else fileCategoryIcon(node.category, node.name),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = node.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = if (node.isDirectory) {
                                        "Folder · ${formatDateShort(node.modifiedAt)}"
                                    } else {
                                        "${formatBytes(node.sizeBytes)} · ${formatDateShort(node.modifiedAt)}"
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Box {
                                    IconButton(onClick = { menuExpanded = true }) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = "Actions")
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false },
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        if (!node.isDirectory) {
                                            DropdownMenuItem(
                                                text = { Text("Import copy to library") },
                                                onClick = {
                                                    menuExpanded = false
                                                    onImportToLibrary(Uri.parse(node.uriString))
                                                }
                                            )
                                        }
                                        if (node.canWrite) {
                                            DropdownMenuItem(
                                                text = { Text("Rename") },
                                                onClick = {
                                                    menuExpanded = false
                                                    renameTarget = node
                                                }
                                            )
                                        }
                                        if (node.canDelete) {
                                            DropdownMenuItem(
                                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                                onClick = {
                                                    menuExpanded = false
                                                    deleteTarget = node
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFolder) {
        TextPromptDialog(
            title = "New external subfolder",
            label = "Folder name",
            onCancel = { showNewFolder = false },
            onSave = { name ->
                showNewFolder = false
                onCreateSubfolder(name)
            }
        )
    }

    renameTarget?.let { node ->
        TextPromptDialog(
            title = "Rename external item",
            label = "New name",
            initialValue = node.name,
            onCancel = { renameTarget = null },
            onSave = { newName ->
                renameTarget = null
                onRenameNode(node, newName)
            }
        )
    }

    deleteTarget?.let { node ->
        ConfirmDialog(
            title = "Delete “${node.name}”?",
            message = "This permanently deletes the item via the Android storage provider.",
            confirmLabel = "Delete",
            isDestructive = true,
            onCancel = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                onDeleteNode(node)
            }
        )
    }
}
