package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DeviceCollectionFilter
import com.example.model.DeviceScanState
import com.example.model.DocumentSubType
import com.example.model.FileCategory
import com.example.model.StorageOverview
import com.example.model.StoragePermissionStatus
import com.example.model.formatBytes
import com.example.ui.components.StoragePermissionBannerCard
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StorageDashboardScreen(
    overview: StorageOverview?,
    recycleBinCount: Int,
    onRefresh: () -> Unit,
    onOpenLargeFiles: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenOldMedia: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenInstalledApps: () -> Unit,
    onOpenCategory: (FileCategory) -> Unit,
    onBack: () -> Unit,
    permissionStatus: StoragePermissionStatus? = null,
    scanState: DeviceScanState? = null,
    onRequestPermission: (() -> Unit)? = null,
    onTriggerRescan: (() -> Unit)? = null,
    onSelectCollection: ((DeviceCollectionFilter) -> Unit)? = null
) {
    BackHandler { onBack() }

    LaunchedEffect(Unit) {
        onRefresh()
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
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("storage_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = "Manage storage",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    if (permissionStatus?.isGranted == true && onTriggerRescan != null) {
                        onTriggerRescan()
                    } else {
                        onRefresh()
                    }
                },
                modifier = Modifier.testTag("storage_refresh_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh storage")
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        if (overview == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 840.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (permissionStatus != null && !permissionStatus.isGranted && onRequestPermission != null) {
                        item {
                            StoragePermissionBannerCard(
                                status = permissionStatus,
                                onRequestPermission = onRequestPermission
                            )
                        }
                    }

                    // Device Storage Donut & Chart Card
                    item {
                        StorageOverviewCard(overview = overview)
                    }

                    // Explicit Transparency Card (App-Accessible vs Device vs Restricted)
                    item {
                        StorageScopeHonestyCard(overview = overview)
                    }

                    // Downloads & Document Subtypes summary when device files are indexed
                    if (overview.deviceIndexedFiles > 0) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Downloads & document breakdown",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                                        .clickable(enabled = onSelectCollection != null) {
                                            onSelectCollection?.invoke(DeviceCollectionFilter.DOWNLOADS)
                                        }
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = "Downloads folder",
                                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "${overview.downloadsCount} files",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        text = formatBytes(overview.downloadsBytes),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                if (overview.documentSubtypes.isNotEmpty()) {
                                    FlowRow(
                                        maxItemsInEachRow = 3,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        overview.documentSubtypes.forEach { stat ->
                                            val collection = when (stat.subtype) {
                                                DocumentSubType.PDF -> DeviceCollectionFilter.PDF
                                                DocumentSubType.WORD -> DeviceCollectionFilter.WORD
                                                DocumentSubType.EXCEL -> DeviceCollectionFilter.EXCEL
                                                DocumentSubType.POWERPOINT -> DeviceCollectionFilter.POWERPOINT
                                                DocumentSubType.TEXT -> DeviceCollectionFilter.TEXT
                                                DocumentSubType.OTHER -> DeviceCollectionFilter.OTHER
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(MaterialTheme.colorScheme.surface)
                                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                                                    .clickable(enabled = onSelectCollection != null) {
                                                        onSelectCollection?.invoke(collection)
                                                    }
                                                    .padding(12.dp)
                                            ) {
                                                Text(
                                                    text = stat.subtype.label,
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "${stat.fileCount} · ${formatBytes(stat.totalBytes)}",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Cleanup & Analysis Tools (Samsung My Files style)
                    item {
                        Text(
                            text = "Storage tools",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StorageToolRow(
                                icon = Icons.Filled.TrendingUp,
                                title = "Large files",
                                subtitle = "Find oversized accessible videos, archives, and documents",
                                onClick = onOpenLargeFiles,
                                testTag = "tool_large_files"
                            )
                            StorageToolRow(
                                icon = Icons.Filled.ContentCopy,
                                title = "Duplicate files",
                                subtitle = "Size pre-filter + SHA-256 verification (user chooses copy to keep)",
                                onClick = onOpenDuplicates,
                                testTag = "tool_duplicates"
                            )
                            StorageToolRow(
                                icon = Icons.Filled.History,
                                title = "Old media",
                                subtitle = "Review older videos, music, and photos by modification date",
                                onClick = onOpenOldMedia,
                                testTag = "tool_old_media"
                            )
                            StorageToolRow(
                                icon = Icons.Filled.DeleteOutline,
                                title = "Recycle Bin ($recycleBinCount)",
                                subtitle = "${formatBytes(overview.recycleBinBytes)} in PD PLAYER Recycle Bin",
                                onClick = onOpenRecycleBin,
                                testTag = "tool_recycle_bin"
                            )
                            StorageToolRow(
                                icon = Icons.Filled.Apps,
                                title = "Installed apps",
                                subtitle = "Inspect visible launchable apps, versions, and storage info",
                                onClick = onOpenInstalledApps,
                                testTag = "tool_installed_apps"
                            )
                        }
                    }

                    // Category Breakdown
                    item {
                        val scanSuffix = if (scanState?.isScanning == true) " (Scanning…)" else ""
                        Text(
                            text = "Accessible categories (${overview.scannedFileCount} files)$scanSuffix",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }

                    items(overview.categories, key = { it.category.name }) { cat ->
                        val color = categoryChartColor(cat.category)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                                .clickable { onOpenCategory(cat.category) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(color)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cat.category.label,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${cat.fileCount} ${if (cat.fileCount == 1) "file" else "files"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = formatBytes(cat.totalBytes),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Largest files preview
                    if (overview.largestFiles.isNotEmpty()) {
                        item {
                            Text(
                                text = "Largest indexed files",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                            )
                        }
                        items(overview.largestFiles.take(4), key = { "lg_${it.id}" }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                                    .clickable { onOpenLargeFiles() }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                                )
                                Text(
                                    text = formatBytes(entry.sizeBytes),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // Detected Storage Volumes
                    if (overview.volumes.isNotEmpty()) {
                        item {
                            Text(
                                text = "Device storage volumes",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                            )
                        }
                        items(overview.volumes, key = { it.id }) { vol ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (vol.isRemovable) Icons.Filled.SdStorage else Icons.Filled.Storage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = vol.description,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val stats = if (vol.totalBytes != null && vol.availableBytes != null) {
                                        "${formatBytes(vol.availableBytes)} free of ${formatBytes(vol.totalBytes)} · ${vol.state}"
                                    } else {
                                        "State: ${vol.state} (Link via SAF to browse)"
                                    }
                                    Text(
                                        text = stats,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
private fun StorageOverviewCard(overview: StorageOverview) {
    val total = overview.deviceTotalBytes.coerceAtLeast(1L).toFloat()
    val appPrivateFrac = (overview.appPrivateBytes / total).coerceIn(0f, 1f)
    val deviceIndexedFrac = (overview.deviceIndexedBytes / total).coerceIn(0f, 1f)
    val recycleFrac = (overview.recycleBinBytes / total).coerceIn(0f, 1f)
    val osFrac = (overview.osAndOtherAppsBytes / total).coerceIn(0f, 1f)
    val usedPct = ((overview.deviceUsedBytes.toDouble() / total) * 100.0).toInt().coerceIn(0, 100)

    val primaryColor = MaterialTheme.colorScheme.primary
    val sharedColor = Color(0xFF34D399)
    val recycleColor = Color(0xFFF59E0B)
    val osColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(22.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Box(
                modifier = Modifier.size(116.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Butt)
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                    var angle = -90f
                    val osSweep = osFrac * 360f
                    if (osSweep > 0.5f) {
                        drawArc(
                            color = osColor,
                            startAngle = angle,
                            sweepAngle = osSweep,
                            useCenter = false,
                            style = stroke
                        )
                        angle += osSweep
                    }
                    val devSweep = deviceIndexedFrac * 360f
                    if (devSweep > 0.5f) {
                        drawArc(
                            color = sharedColor,
                            startAngle = angle,
                            sweepAngle = devSweep.coerceAtLeast(3f),
                            useCenter = false,
                            style = stroke
                        )
                        angle += devSweep
                    }
                    val appSweep = appPrivateFrac * 360f
                    if (appSweep > 0.5f) {
                        drawArc(
                            color = primaryColor,
                            startAngle = angle,
                            sweepAngle = appSweep.coerceAtLeast(3f),
                            useCenter = false,
                            style = stroke
                        )
                        angle += appSweep
                    }
                    val recSweep = recycleFrac * 360f
                    if (recSweep > 0.5f) {
                        drawArc(
                            color = recycleColor,
                            startAngle = angle,
                            sweepAngle = recSweep.coerceAtLeast(2f),
                            useCenter = false,
                            style = stroke
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "$usedPct%",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Used",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "${formatBytes(overview.deviceUsedBytes)} used",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${formatBytes(overview.deviceAvailableBytes)} free · ${formatBytes(overview.deviceTotalBytes)} total",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                LegendDotRow(sharedColor, "Shared device files", formatBytes(overview.deviceIndexedBytes))
                LegendDotRow(primaryColor, "PD PLAYER library", formatBytes(overview.appPrivateBytes))
                LegendDotRow(recycleColor, "Recycle Bin", formatBytes(overview.recycleBinBytes))
                LegendDotRow(osColor, "OS, System & other apps", formatBytes(overview.osAndOtherAppsBytes))
            }
        }
    }
}

@Composable
private fun LegendDotRow(color: Color, label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun StorageScopeHonestyCard(overview: StorageOverview) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = Icons.Filled.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Measured storage scope",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Accessible files total ${formatBytes(overview.totalAccessibleBytes)} " +
                    "(${formatBytes(overview.deviceIndexedBytes)} across ${overview.deviceIndexedFiles} indexed shared files, " +
                    "${formatBytes(overview.appPrivateBytes)} in PD PLAYER, " +
                    "${formatBytes(overview.linkedAccessibleBytes)} in linked SAF folders, " +
                    "${formatBytes(overview.recycleBinBytes)} in Recycle Bin). " +
                    "The remaining ${formatBytes(overview.osAndOtherAppsBytes)} belongs to Android OS, Android/data, Android/obb, and system partitions protected by Android security.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (overview.linkedUnreadableCount > 0) {
                Text(
                    text = "${overview.linkedUnreadableCount} linked folder(s) currently have revoked SAF permission.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun StorageToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun categoryChartColor(category: FileCategory): Color {
    return when (category) {
        FileCategory.VIDEO -> Color(0xFF38BDF8)
        FileCategory.AUDIO -> Color(0xFF34D399)
        FileCategory.IMAGE -> Color(0xFFF472B6)
        FileCategory.DOCUMENT -> Color(0xFFA78BFA)
        FileCategory.ARCHIVE -> Color(0xFFFBBF24)
        FileCategory.APK -> Color(0xFFFB923C)
        FileCategory.OTHER -> Color(0xFF94A3B8)
    }
}
