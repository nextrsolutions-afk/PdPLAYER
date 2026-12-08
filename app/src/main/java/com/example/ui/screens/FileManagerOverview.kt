package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LibraryState
import com.example.model.DeviceCollectionFilter
import com.example.model.DocumentSubType
import com.example.model.FileCategory
import com.example.model.FileEntry
import com.example.model.StorageOverview
import com.example.model.formatBytes
import com.example.ui.components.DeviceScanProgressBanner
import com.example.ui.components.FileEntryListTile
import com.example.ui.components.FileTileAction
import com.example.ui.components.StoragePermissionBannerCard
import com.example.ui.theme.JetBrainsMonoFamily
import java.io.File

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
    onTriggerDeviceScan: (() -> Unit)? = null,
    onCancelDeviceScan: (() -> Unit)? = null,
    onSelectCollection: ((DeviceCollectionFilter) -> Unit)? = null,
    onOpenDeviceDirectory: ((String?) -> Unit)? = null
) {
    val libCounts = state.files.groupingBy { it.category }.eachCount()
    val libSizes = state.files.groupBy { it.category }.mapValues { (_, list) -> list.sumOf { it.sizeBytes } }

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (!state.permissionStatus.isGranted && onRequestStoragePermission != null) {
            StoragePermissionBannerCard(
                status = state.permissionStatus,
                onRequestPermission = onRequestStoragePermission
            )
        } else if (state.permissionStatus.isGranted && onTriggerDeviceScan != null) {
            DeviceScanProgressBanner(
                scanState = state.deviceScanState,
                onCancel = { onCancelDeviceScan?.invoke() },
                onRefresh = onTriggerDeviceScan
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
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                        val totalFiles = state.files.size + state.deviceStats.totalFiles
                        val subtitle = if (storageOverview != null) {
                            "${formatBytes(storageOverview.deviceUsedBytes)} used of ${formatBytes(storageOverview.deviceTotalBytes)} · $totalFiles accessible files"
                        } else {
                            "$totalFiles files · ${formatBytes(state.totalDisplayBytes + state.deviceStats.totalBytes)} accessible"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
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
                    Triple(FileCategory.APK, Icons.Filled.Android, "APK"),
                    Triple(FileCategory.OTHER, Icons.Filled.InsertDriveFile, "Other")
                )
                tiles.forEach { (cat, icon, label) ->
                    val devTotals = state.deviceStats.categoryTotals[cat]
                    val count = (libCounts[cat] ?: 0) + (devTotals?.first ?: 0)
                    val size = (libSizes[cat] ?: 0L) + (devTotals?.second ?: 0L)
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
        }

        // Document types & Smart collections
        if (onSelectCollection != null && state.permissionStatus.isGranted) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Collections & document types",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val subtypeCounts = state.deviceStats.documentSubtypes.associateBy { it.subtype }
                    val pills = listOf(
                        Triple(DeviceCollectionFilter.DOWNLOADS, Icons.Filled.Download, "Downloads (${state.deviceStats.downloadsCount})"),
                        Triple(DeviceCollectionFilter.RECENT, Icons.Filled.History, "Recent (${state.deviceStats.recentCount})"),
                        Triple(DeviceCollectionFilter.LARGE, Icons.Filled.TrendingUp, "Large (${state.deviceStats.largeCount})"),
                        Triple(DeviceCollectionFilter.PDF, Icons.Filled.PictureAsPdf, "PDF (${subtypeCounts[DocumentSubType.PDF]?.fileCount ?: 0})"),
                        Triple(DeviceCollectionFilter.WORD, Icons.Filled.Description, "Word (${subtypeCounts[DocumentSubType.WORD]?.fileCount ?: 0})"),
                        Triple(DeviceCollectionFilter.EXCEL, Icons.Filled.TableChart, "Excel (${subtypeCounts[DocumentSubType.EXCEL]?.fileCount ?: 0})"),
                        Triple(DeviceCollectionFilter.POWERPOINT, Icons.Filled.Slideshow, "Slides (${subtypeCounts[DocumentSubType.POWERPOINT]?.fileCount ?: 0})"),
                        Triple(DeviceCollectionFilter.TEXT, Icons.Filled.TextSnippet, "Text (${subtypeCounts[DocumentSubType.TEXT]?.fileCount ?: 0})")
                    )
                    pills.forEach { (filter, icon, label) ->
                        FilterChip(
                            selected = false,
                            onClick = { onSelectCollection(filter) },
                            leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        // Storage Locations (Device Storage + App Library + Linked SAF / SD / USB)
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

            if (state.permissionStatus.isGranted && onOpenDeviceDirectory != null) {
                if (state.deviceStorageRoots.isEmpty()) {
                    LocationCard(
                        icon = Icons.Filled.PhoneAndroid,
                        title = "Internal Shared Storage",
                        subtitle = "${state.deviceStats.totalFiles} files · ${formatBytes(state.deviceStats.totalBytes)} · Tap to browse",
                        onClick = { onOpenDeviceDirectory(null) }
                    )
                } else {
                    state.deviceStorageRoots.forEachIndexed { idx, rootPath ->
                        val title = if (idx == 0) "Internal Shared Storage" else "External Volume (${File(rootPath).name})"
                        LocationCard(
                            icon = if (idx == 0) Icons.Filled.PhoneAndroid else Icons.Filled.SdStorage,
                            title = title,
                            subtitle = if (idx == 0) {
                                "${state.deviceStats.totalFiles} indexed files · ${formatBytes(state.deviceStats.totalBytes)} · Browse folders"
                            } else {
                                "$rootPath · Browse folders"
                            },
                            onClick = { onOpenDeviceDirectory(rootPath) }
                        )
                    }
                }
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
            }
        }

        // Recent files preview (device recent merged with library)
        val recent = (storageOverview?.recentFiles?.takeIf { it.isNotEmpty() } ?: state.recentlyAddedFiles).take(4)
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
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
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
