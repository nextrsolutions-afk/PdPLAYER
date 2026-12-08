package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.SubtitlePosition
import com.example.model.SubtitleSize
import com.example.model.SubtitleStyle
import com.example.model.UserPreferences
import com.example.ui.MediaTrackOption
import com.example.ui.PlayerUiState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PdColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubtitleSettingsBottomSheet(
    playerState: PlayerUiState,
    preferences: UserPreferences,
    onDismiss: () -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onSelectEmbeddedSubtitle: (MediaTrackOption) -> Unit,
    onDisableSubtitles: () -> Unit,
    onAdjustSync: (Long) -> Unit,
    onResetSync: () -> Unit,
    onUpdatePreferences: ((UserPreferences) -> UserPreferences) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PdColors.DarkSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Subtitles & appearance",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = PdColors.DarkTextPrimary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(PdColors.MintDark.copy(alpha = 0.14f))
                    .clickable {
                        onDismiss()
                        onPickExternalSubtitle()
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("subtitle_load_external_button"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    tint = PdColors.MintDark
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Load SRT or VTT file",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = PdColors.MintDark
                    )
                    playerState.externalSubtitleName?.let { name ->
                        Text(
                            text = "Active: $name (${playerState.externalSubtitles.size} cues)",
                            style = MaterialTheme.typography.bodySmall,
                            color = PdColors.DarkTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (playerState.subtitleTracks.isNotEmpty()) {
                Text(
                    text = "Embedded tracks",
                    style = MaterialTheme.typography.labelLarge,
                    color = PdColors.DarkTextSecondary
                )
                playerState.subtitleTracks.forEach { track ->
                    val isActive = track.isSelected && playerState.externalSubtitles.isEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isActive) PdColors.MintDark.copy(alpha = 0.16f) else PdColors.DarkSurfaceHigh)
                            .clickable(enabled = track.isSupported) {
                                onSelectEmbeddedSubtitle(track)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.label,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (isActive) PdColors.MintDark else PdColors.DarkTextPrimary
                            )
                            if (!track.isSupported) {
                                Text(
                                    text = "Unsupported subtitle codec",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PdColors.DarkError
                                )
                            }
                        }
                        if (isActive) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Selected",
                                tint = PdColors.MintDark
                            )
                        }
                    }
                }
            }

            if (playerState.externalSubtitles.isNotEmpty() || playerState.subtitleTracks.any { it.isSelected }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(PdColors.DarkSurfaceHigh)
                        .clickable {
                            onDisableSubtitles()
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("subtitle_turn_off_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        tint = PdColors.DarkTextSecondary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Turn subtitles off",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PdColors.DarkTextPrimary
                    )
                }
            }

            if (playerState.externalSubtitles.isNotEmpty()) {
                HorizontalDivider(color = PdColors.DarkOutline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Subtitle sync offset",
                        style = MaterialTheme.typography.labelLarge,
                        color = PdColors.DarkTextPrimary
                    )
                    val sec = playerState.subtitleOffsetMs / 1000.0
                    val sign = if (sec > 0) "+" else ""
                    Text(
                        text = String.format(Locale.US, "%s%.2fs", sign, sec),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                        color = PdColors.MintDark
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SyncStepChip("-0.5s", modifier = Modifier.weight(1f)) { onAdjustSync(-500L) }
                    SyncStepChip("-0.25s", modifier = Modifier.weight(1f)) { onAdjustSync(-250L) }
                    SyncStepChip("Reset", modifier = Modifier.weight(1f)) { onResetSync() }
                    SyncStepChip("+0.25s", modifier = Modifier.weight(1f)) { onAdjustSync(250L) }
                    SyncStepChip("+0.5s", modifier = Modifier.weight(1f).testTag("subtitle_sync_plus_500")) { onAdjustSync(500L) }
                }
            }

            HorizontalDivider(color = PdColors.DarkOutline)

            Text(
                text = "Text size",
                style = MaterialTheme.typography.labelLarge,
                color = PdColors.DarkTextSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SubtitleSize.entries.forEach { size ->
                    OptionPill(
                        label = size.label,
                        selected = preferences.subtitleSize == size,
                        onClick = { onUpdatePreferences { it.copy(subtitleSize = size) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text(
                text = "Position",
                style = MaterialTheme.typography.labelLarge,
                color = PdColors.DarkTextSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SubtitlePosition.entries.forEach { pos ->
                    OptionPill(
                        label = pos.label,
                        selected = preferences.subtitlePosition == pos,
                        onClick = { onUpdatePreferences { it.copy(subtitlePosition = pos) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text(
                text = "Appearance",
                style = MaterialTheme.typography.labelLarge,
                color = PdColors.DarkTextSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SubtitleStyle.entries.forEach { style ->
                    OptionPill(
                        label = style.label,
                        selected = preferences.subtitleStyle == style,
                        onClick = { onUpdatePreferences { it.copy(subtitleStyle = style) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncStepChip(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(PdColors.DarkSurfaceHigh)
            .border(1.dp, PdColors.DarkOutline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
            color = PdColors.DarkTextPrimary
        )
    }
}

@Composable
private fun OptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) PdColors.MintDark else PdColors.DarkSurfaceHigh)
            .border(
                width = 1.dp,
                color = if (selected) PdColors.MintDark else PdColors.DarkOutline,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) PdColors.DarkBg else PdColors.DarkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
