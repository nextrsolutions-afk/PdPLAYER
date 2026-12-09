package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.FolderLock
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LibraryState
import com.example.data.StoragePermissionStatus
import com.example.model.DiscoveredFilterCategory
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.FileTypeRegistry
import com.example.model.StorageOverview
import com.example.model.formatBytes
import com.example.ui.components.DeviceScanProgressBanner
import com.example.ui.components.FileEntryListTile
import com.example.ui.components.FileTileAction
import com.example.ui.components.StoragePermissionCard
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FileManagerOverviewContent(
    state: LibraryState,
    storageOverview: StorageOverview?,
    loadThumbnail: suspend (FileEntry) -> Bitmap?,
    onSelectCategory: (FileCategory) -> Unit,
    onOpenLibraryRoot: () -> Unit,
    onOpenStorageDashboard: () -> Unit,
    onOpenLargeFiles: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenOldMedia: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenInstalledApps: () -> Unit,
    onOpenSafFolder: (Uri, String) -> Unit,
    onLinkExternalFolder: () -> Unit,
    onOpenFile: (FileEntry) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onFileAction: (FileEntry, FileTileAction) -> Unit,
    onRequestStoragePermission: (() -> Unit)? = null,
    onDismissStorageBanner: (() -> Unit)? = null,
    onOpenDeviceBrowser: (() -> Unit)? = null,
    onSelectDiscoveredFilter: ((DiscoveredFilterCategory) -> Unit)? = null,
    onCancelDeviceScan: (() -> Unit)? = null,
    onOpenPrivateFolder: (() -> Unit)? = null
) {
    val allFiles = state.allAccessibleFiles
    val (categoryCounts, categorySizes) = remember(state.files, state.discoveredFiles) {
        val counts = allFiles.groupingBy { it.category }.eachCount()
        val sizes = allFiles.groupBy { it.category }.mapValues { (_, list) -> list.sumOf { it.sizeBytes } }
        counts to sizes
    }

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (onRequestStoragePermission != null &&
            state.storagePermissionStatus != StoragePermissionStatus.GRANTED &&
            !state.storageBannerDismissed
        ) {
            StoragePermissionCard(
                status = state.storagePermissionStatus,
                onRequestPermission = onRequestStoragePermission,
                onDismiss = onDismissStorageBanner
            )
        }

        if (state.deviceScanProgress.isScanning && onCancelDeviceScan != null) {
            DeviceScanProgressBanner(
                progress = state.deviceScanProgress,
                onCancel = onCancelDeviceScan
            )
        }
        // Storage summary card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
                .clickable(onClick = onOpenStorageDashboard)
                .padding(16.dp)
                .testTag("overview_storage_card"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Manage storage",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val subtitle = if (storageOverview != null) {
                            "${formatBytes(storageOverview.deviceUsedBytes)} used of ${formatBytes(storageOverview.deviceTotalBytes)} · ${formatBytes(storageOverview.totalAccessibleBytes)} accessible"
                        } else {
                            "${allFiles.size} files · ${formatBytes(state.totalDisplayBytes)} accessible"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Open storage dashboard")
            }

            if (storageOverview != null && storageOverview.deviceTotalBytes > 0L) {
                val frac = (storageOverview.deviceUsedBytes.toFloat() / storageOverview.deviceTotalBytes.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }

        // Categories grid
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Categories",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            FlowRow(
                maxItemsInEachRow = 3,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val tiles = listOf(
                    Triple(FileCategory.IMAGE, Icons.Filled.Image, "Images"),
                    Triple(FileCategory.VIDEO, Icons.Filled.Movie, "Videos"),
                    Triple(FileCategory.AUDIO, Icons.Filled.GraphicEq, "Audio"),
                    Triple(FileCategory.DOCUMENT, Icons.Filled.Description, "Documents"),
                    Triple(FileCategory.ARCHIVE, Icons.Filled.FolderZip, "Archives"),
                    Triple(FileCategory.APK, Icons.Filled.Android, "Installers")
                )
                tiles.forEach { (cat, icon, label) ->
                    val count = categoryCounts[cat] ?: 0
                    val size = categorySizes[cat] ?: 0L
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                            .clickable { onSelectCategory(cat) }
                            .padding(12.dp)
                            .testTag("overview_cat_${cat.name.lowercase()}"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$count · ${formatBytes(size)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (onSelectDiscoveredFilter != null) {
                val quickFilterCounts = remember(state.files, state.discoveredFiles) {
                    val quickFilters = listOf(
                        DiscoveredFilterCategory.DOWNLOADS,
                        DiscoveredFilterCategory.RECENTLY_MODIFIED,
                        DiscoveredFilterCategory.LARGE_FILES,
                        DiscoveredFilterCategory.PDF,
                        DiscoveredFilterCategory.WORD,
                        DiscoveredFilterCategory.EXCEL,
                        DiscoveredFilterCategory.POWERPOINT,
                        DiscoveredFilterCategory.TEXT
                    )
                    quickFilters.map { filter ->
                        filter to allFiles.count { FileTypeRegistry.matchesFilter(it, filter) }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    quickFilterCounts.forEach { (filter, count) ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(999.dp))
                                .clickable { onSelectDiscoveredFilter(filter) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("overview_quick_filter_${filter.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${filter.label} ($count)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Storage Locations (Internal Device Storage + App Library + Linked SAF / SD / USB)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Storage locations",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                OutlinedButton(
                    onClick = onLinkExternalFolder,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Link / SD / USB", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (onOpenDeviceBrowser != null) {
                val deviceSubtitle = if (state.storagePermissionStatus == StoragePermissionStatus.GRANTED) {
                    "${state.discoveredFiles.size} discovered files · ${formatBytes(state.totalDiscoveredBytes)} · Browse device folders"
                } else {
                    "Grant all files access to browse shared device folders"
                }
                LocationCard(
                    icon = Icons.Filled.Storage,
                    title = "Internal Storage (Device folders)",
                    subtitle = deviceSubtitle,
                    isError = state.storagePermissionStatus == StoragePermissionStatus.REVOKED,
                    modifier = Modifier.testTag("overview_device_storage_card"),
                    onClick = onOpenDeviceBrowser
                )
            }

            LocationCard(
                icon = Icons.Filled.Folder,
                title = "App Library (Internal)",
                subtitle = "${state.files.count { !it.isLinkedExternal }} files · ${state.folders.size} folders · ${formatBytes(state.totalStorageBytes)}",
                onClick = onOpenLibraryRoot
            )

            state.linkedFolders.forEach { linked ->
                LocationCard(
                    icon = Icons.Filled.SdStorage,
                    title = linked.displayName,
                    subtitle = if (linked.permissionLost) {
                        "Permission revoked — tap to relink or unlink in Settings"
                    } else {
                        "External / SAF folder · Tap to browse nested directories"
                    },
                    isError = linked.permissionLost,
                    onClick = { onOpenSafFolder(Uri.parse(linked.uri), linked.displayName) }
                )
            }
        }

        // Utilities row
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Utilities",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            FlowRow(
                maxItemsInEachRow = 2,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                UtilityTile(Icons.Filled.TrendingUp, "Large files", "Oversized files", Modifier.weight(1f), onOpenLargeFiles)
                UtilityTile(Icons.Filled.ContentCopy, "Duplicates", "SHA-256 check", Modifier.weight(1f), onOpenDuplicates)
                UtilityTile(Icons.Filled.History, "Old media", "By timestamp", Modifier.weight(1f), onOpenOldMedia)
                UtilityTile(Icons.Filled.DeleteOutline, "Recycle Bin", "${state.recycleBin.size} items", Modifier.weight(1f), onOpenRecycleBin)
                UtilityTile(Icons.Filled.Apps, "Installed apps", "Launch & info", Modifier.weight(1f), onOpenInstalledApps)
                if (onOpenPrivateFolder != null) UtilityTile(Icons.Filled.FolderLock, "Private Folder", "Encrypted files", Modifier.weight(1f), onOpenPrivateFolder)
            }
        }

        // Recent files preview
        val recent = remember(state.files, state.discoveredFiles) { state.recentlyAddedFiles.take(4) }
        if (recent.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Recent files",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                recent.forEach { entry ->
                    FileEntryListTile(
                        entry = entry,
                        loadThumbnail = loadThumbnail,
                        onTap = { onOpenFile(entry) },
                        onFavorite = { onToggleFavorite(entry.id) },
                        onMenuAction = { action -> onFileAction(entry, action) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LocationCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun UtilityTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
