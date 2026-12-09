package com.example.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import com.example.data.StoragePermissionStatus
import com.example.model.formatDateTime
import com.example.BuildConfig
import com.example.R
import com.example.data.LibraryState
import com.example.model.FileLayoutMode
import com.example.model.MediaSort
import com.example.model.SubtitlePosition
import com.example.model.SubtitleSize
import com.example.model.SubtitleStyle
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import com.example.model.formatBytes
import com.example.ui.components.ConfirmDialog
import com.example.ui.theme.JetBrainsMonoFamily

private val DEFAULT_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

@Composable
fun SettingsScreen(
    state: LibraryState,
    onSetThemeMode: (ThemeMode) -> Unit,
    onUpdatePreferences: ((UserPreferences) -> UserPreferences) -> Unit,
    onClearCache: () -> Unit,
    onClearPlaybackHistory: () -> Unit,
    onSyncLinkedFolders: () -> Unit,
    onUnlinkFolder: (String) -> Unit,
    onLinkFolderClick: () -> Unit,
    modifier: Modifier = Modifier,
    onRequestStoragePermission: (() -> Unit)? = null,
    onRefreshDeviceScan: (() -> Unit)? = null
) {
    val totalCount = state.items.size
    val privateBytes = state.totalStorageBytes
    val prefs = state.preferences
    var confirmClearHistory by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Control how PD PLAYER looks, organizes files, and plays media.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
                    .testTag("settings_list"),
                contentPadding = PaddingValues(start = 20.dp, top = 22.dp, end = 20.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Appearance section
                item {
                    SectionTitle(stringResource(R.string.settings_appearance))
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.background)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ThemeOptionButton(
                                label = "System",
                                icon = Icons.Filled.Monitor,
                                selected = state.themeMode == ThemeMode.SYSTEM,
                                onClick = { onSetThemeMode(ThemeMode.SYSTEM) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("theme_system_button")
                            )
                            ThemeOptionButton(
                                label = "Dark",
                                icon = Icons.Filled.DarkMode,
                                selected = state.themeMode == ThemeMode.DARK,
                                onClick = { onSetThemeMode(ThemeMode.DARK) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("theme_dark_button")
                            )
                            ThemeOptionButton(
                                label = "Light",
                                icon = Icons.Filled.LightMode,
                                selected = state.themeMode == ThemeMode.LIGHT,
                                onClick = { onSetThemeMode(ThemeMode.LIGHT) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("theme_light_button")
                            )
                        }
                    }
                }

                // Device storage & permissions
                item {
                    SectionTitle("Device storage & permissions")
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsCard {
                        val granted = state.storagePermissionStatus == StoragePermissionStatus.GRANTED
                        val revoked = state.storagePermissionStatus == StoragePermissionStatus.REVOKED
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (revoked) MaterialTheme.colorScheme.errorContainer
                                        else MaterialTheme.colorScheme.primaryContainer
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Storage,
                                    contentDescription = null,
                                    tint = if (revoked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when (state.storagePermissionStatus) {
                                        StoragePermissionStatus.GRANTED -> "All files access granted"
                                        StoragePermissionStatus.REVOKED -> "All files access revoked"
                                        StoragePermissionStatus.DENIED -> "All files access not granted"
                                    },
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (revoked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (granted) {
                                        "${state.discoveredFiles.size} discovered files · ${formatBytes(state.totalDiscoveredBytes)}"
                                    } else {
                                        "Grant shared-storage access so PD PLAYER automatically finds videos, music, PDFs, Office documents, archives, and APKs."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (state.deviceScanProgress.lastCompletedAt != null) {
                            val skipped = state.deviceScanProgress.skippedRestrictedCount
                            Text(
                                text = "Last scan: ${formatDateTime(state.deviceScanProgress.lastCompletedAt)} · " +
                                    if (skipped > 0) "$skipped restricted system folder(s) skipped" else "Restricted OS paths skipped",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (onRequestStoragePermission != null) {
                                Button(
                                    onClick = onRequestStoragePermission,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_storage_permission_button")
                                ) {
                                    Text(
                                        text = when (state.storagePermissionStatus) {
                                            StoragePermissionStatus.GRANTED -> "Manage permission"
                                            StoragePermissionStatus.REVOKED -> "Re-enable access"
                                            StoragePermissionStatus.DENIED -> "Allow all files"
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                            if (onRefreshDeviceScan != null && granted) {
                                OutlinedButton(
                                    onClick = onRefreshDeviceScan,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_rescan_storage_button")
                                ) {
                                    Text(
                                        text = if (state.deviceScanProgress.isScanning) "Scanning…" else "Rescan device",
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // Library & layout defaults
                item {
                    SectionTitle("Library & layout")
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsCard {
                        Text(
                            text = "Default sorting",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MediaSort.entries.forEach { sort ->
                                SegmentedChoiceChip(
                                    label = sort.label,
                                    selected = prefs.defaultSort == sort,
                                    onClick = { onUpdatePreferences { it.copy(defaultSort = sort) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

                        Text(
                            text = "Default file layout",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FileLayoutMode.entries.forEach { layout ->
                                SegmentedChoiceChip(
                                    label = layout.label,
                                    selected = prefs.defaultLayout == layout,
                                    onClick = { onUpdatePreferences { it.copy(defaultLayout = layout) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Playback preferences
                item {
                    SectionTitle("Playback")
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsCard {
                        Text(
                            text = "Default playback speed",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DEFAULT_SPEEDS.forEach { spd ->
                                SegmentedChoiceChip(
                                    label = "${spd}×",
                                    selected = prefs.defaultSpeed == spd,
                                    onClick = { onUpdatePreferences { it.copy(defaultSpeed = spd) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

                        SettingsSwitchRow(
                            title = "Resume playback",
                            subtitle = "Start videos and tracks where you left off.",
                            checked = prefs.autoResume,
                            testTag = "pref_auto_resume_switch",
                            onCheckedChange = { checked ->
                                onUpdatePreferences { it.copy(autoResume = checked) }
                            }
                        )
                        SettingsSwitchRow(
                            title = "Auto-play next item",
                            subtitle = "Advance automatically to the next item in the queue.",
                            checked = prefs.autoPlayNext,
                            testTag = "pref_autoplay_next_switch",
                            onCheckedChange = { checked ->
                                onUpdatePreferences { it.copy(autoPlayNext = checked) }
                            }
                        )
                        SettingsSwitchRow(
                            title = "Background audio playback",
                            subtitle = "Keep audio playing with notification controls when leaving the player.",
                            checked = prefs.backgroundAudioEnabled,
                            testTag = "pref_bg_audio_switch",
                            onCheckedChange = { checked ->
                                onUpdatePreferences { it.copy(backgroundAudioEnabled = checked) }
                            }
                        )
                    }
                }

                // Subtitle preferences
                item {
                    SectionTitle("Subtitles")
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsCard {
                        Text(
                            text = "Size",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SubtitleSize.entries.forEach { size ->
                                SegmentedChoiceChip(
                                    label = size.label,
                                    selected = prefs.subtitleSize == size,
                                    onClick = { onUpdatePreferences { it.copy(subtitleSize = size) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Text(
                            text = "Position",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SubtitlePosition.entries.forEach { pos ->
                                SegmentedChoiceChip(
                                    label = pos.label,
                                    selected = prefs.subtitlePosition == pos,
                                    onClick = { onUpdatePreferences { it.copy(subtitlePosition = pos) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Text(
                            text = "Style",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SubtitleStyle.entries.forEach { style ->
                                SegmentedChoiceChip(
                                    label = style.label,
                                    selected = prefs.subtitleStyle == style,
                                    onClick = { onUpdatePreferences { it.copy(subtitleStyle = style) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Thumbnails & Cache management
                item {
                    SectionTitle("Thumbnails & cache")
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsCard {
                        SettingsSwitchRow(
                            title = "Generate media thumbnails",
                            subtitle = "Extract video frame previews and embedded album artwork.",
                            checked = prefs.thumbnailsEnabled,
                            testTag = "pref_thumbnails_switch",
                            onCheckedChange = { checked ->
                                onUpdatePreferences { it.copy(thumbnailsEnabled = checked) }
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CleaningServices,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "Thumbnail & temp cache",
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = formatBytes(state.cacheBytes),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("settings_cache_size_text")
                                    )
                                }
                            }
                            TextButton(
                                onClick = onClearCache,
                                modifier = Modifier.testTag("settings_clear_cache_button")
                            ) {
                                Text("Clear cache")
                            }
                        }
                    }
                }

                // Storage scanning & File operations
                item {
                    SectionTitle("Scanning & file operations")
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsCard {
                        SettingsSwitchRow(
                            title = "Skip duplicate files",
                            subtitle = "Check SHA-256 content hashes before copying imported files.",
                            checked = prefs.skipDuplicatesOnImport,
                            testTag = "pref_skip_duplicates_switch",
                            onCheckedChange = { checked ->
                                onUpdatePreferences { it.copy(skipDuplicatesOnImport = checked) }
                            }
                        )
                        SettingsSwitchRow(
                            title = "Confirm before deleting",
                            subtitle = "Ask for confirmation when deleting single files.",
                            checked = prefs.confirmBeforeDelete,
                            testTag = "pref_confirm_delete_switch",
                            onCheckedChange = { checked ->
                                onUpdatePreferences { it.copy(confirmBeforeDelete = checked) }
                            }
                        )
                        SettingsSwitchRow(
                            title = "Auto-sync linked folders",
                            subtitle = "Refresh SAF external folders automatically on app launch.",
                            checked = prefs.autoSyncLinkedFolders,
                            testTag = "pref_auto_sync_switch",
                            onCheckedChange = { checked ->
                                onUpdatePreferences { it.copy(autoSyncLinkedFolders = checked) }
                            }
                        )
                    }
                }

                // External SAF folders section
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionTitle("External folders (SAF)")
                        if (state.linkedFolders.isNotEmpty()) {
                            IconButton(
                                onClick = onSyncLinkedFolders,
                                modifier = Modifier.testTag("sync_linked_folders_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Refresh linked folders",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    SettingsCard {
                        if (state.linkedFolders.isEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(onClick = onLinkFolderClick)
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Link a device folder",
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Grant persistent read access via Android Storage Access Framework without duplicating files.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            state.linkedFolders.forEach { linked ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.FolderOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = linked.displayName,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (linked.permissionLost) {
                                                "Permission revoked — tap Refresh or relink"
                                            } else {
                                                "Persistent SAF access active"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (linked.permissionLost) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                    IconButton(onClick = { onUnlinkFolder(linked.uri) }) {
                                        Icon(
                                            imageVector = Icons.Filled.LinkOff,
                                            contentDescription = "Unlink folder",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Privacy and storage section
                item {
                    SectionTitle(stringResource(R.string.settings_privacy_title))
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_privacy_headline),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.settings_privacy_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "$totalCount ${if (totalCount == 1) "file" else "files"} in library · ${formatBytes(privateBytes)} private storage",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { confirmClearHistory = true }
                                .padding(vertical = 6.dp)
                                .testTag("settings_clear_history_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteSweep,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "Clear playback history",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Reset recently played and saved resume positions.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // About section
                item {
                    SectionTitle(stringResource(R.string.settings_about))
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) · Jetpack Media3",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Device hardware and software decoders govern supported codecs and tracks.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClearHistory) {
        ConfirmDialog(
            title = "Clear playback history?",
            message = "This removes recently played history and saved resume positions. Your media files and playlists will not be touched.",
            onCancel = { confirmClearHistory = false },
            onConfirm = {
                confirmClearHistory = false
                onClearPlaybackHistory()
            }
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(22.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        content()
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SegmentedChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.background
            )
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onBackground
    )
}

@Composable
private fun ThemeOptionButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.background
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}
