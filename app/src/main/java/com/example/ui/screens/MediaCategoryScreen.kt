package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.LibraryState
import com.example.model.FileLayoutMode
import com.example.model.MediaFilter
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.MediaSort
import com.example.model.MediaSourceClassifier
import com.example.ui.components.MediaFilterChipRow
import com.example.ui.components.MediaGridCard
import com.example.ui.components.MediaTile
import com.example.ui.components.MediaTileAction

@Composable
fun MediaCategoryScreen(
    state: LibraryState,
    kind: MediaKind,
    onImportClick: () -> Unit,
    onOpenMedia: (List<MediaItem>, Int) -> Unit,
    onToggleFavorite: (String) -> Unit,
    thumbnailLoader: (suspend (MediaItem) -> Bitmap?)? = null,
    onMenuAction: ((MediaItem, MediaTileAction) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var sort by remember(state.preferences.defaultSort) { mutableStateOf(state.preferences.defaultSort) }
    var layoutMode by remember(state.preferences.defaultLayout) { mutableStateOf(state.preferences.defaultLayout) }
    var activeFilter by remember { mutableStateOf(MediaFilter.ALL) }
    var showVoiceRecordings by remember(kind) { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val title = if (kind == MediaKind.VIDEO) "Videos" else "Music"

    var visibleLimit by remember(kind, query, sort, activeFilter, showVoiceRecordings) { mutableIntStateOf(150) }

    val items = remember(state.items, state.discoveredFiles, kind, query, sort, activeFilter) {
        val filtered = state.itemsFor(kind = kind).filter { item ->
            val matchesQuery = query.isBlank() ||
                item.name.contains(query, ignoreCase = true) ||
                (item.title?.contains(query, ignoreCase = true) == true) ||
                (item.artist?.contains(query, ignoreCase = true) == true) ||
                (item.deviceFilePath?.contains(query, ignoreCase = true) == true)
            val matchesFilter = when (activeFilter) {
                MediaFilter.ALL -> true
                MediaFilter.FAVORITES -> item.favorite
                MediaFilter.RECENT -> item.lastPlayedAt != null
                MediaFilter.LOCAL -> !item.isLinkedExternal && !item.isDeviceFile
                MediaFilter.DEVICE -> item.isDeviceFile
                MediaFilter.EXTERNAL -> item.isLinkedExternal
            }
            matchesQuery && matchesFilter
        }
        when (sort) {
            MediaSort.NAME -> filtered.sortedBy { it.displayTitle.lowercase() }
            MediaSort.ADDED -> filtered.sortedByDescending { it.addedAt }
            MediaSort.SIZE -> filtered.sortedByDescending { it.sizeBytes }
        }
    }
    val musicLibraryItems = remember(items, kind) {
        if (kind != MediaKind.AUDIO) items
        else items.filterNot { item ->
            MediaSourceClassifier.isMessagingAppVoiceNote(item.name, item.deviceFilePath)
        }
    }
    val voiceRecordingCount = remember(musicLibraryItems) {
        musicLibraryItems.count { MediaSourceClassifier.isVoiceRecording(it.name, it.deviceFilePath) }
    }
    val songCount = remember(musicLibraryItems) {
        musicLibraryItems.count { !MediaSourceClassifier.isVoiceRecording(it.name, it.deviceFilePath) }
    }
    val displayItems = remember(musicLibraryItems, kind, showVoiceRecordings) {
        if (kind != MediaKind.AUDIO) musicLibraryItems
        else musicLibraryItems.filter { item ->
            MediaSourceClassifier.isVoiceRecording(item.name, item.deviceFilePath) == showVoiceRecordings
        }
    }
    val visibleItems = remember(displayItems, visibleLimit) {
        if (displayItems.size > visibleLimit) displayItems.take(visibleLimit) else displayItems
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            AnimatedContent(
                targetState = searching,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "category_search_anim",
                modifier = Modifier.weight(1f)
            ) { isSearching ->
                if (isSearching) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { inner ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (query.isEmpty()) {
                                    Text(
                                        text = "Search $title",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                inner()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("category_search_input")
                    )
                } else {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        searching = !searching
                        if (!searching) query = ""
                    },
                    modifier = Modifier.testTag("category_search_button")
                ) {
                    Icon(
                        imageVector = if (searching) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (searching) "Close search" else "Search",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                IconButton(
                    onClick = {
                        layoutMode = if (layoutMode == FileLayoutMode.LIST) FileLayoutMode.GRID else FileLayoutMode.LIST
                    },
                    modifier = Modifier.testTag("category_layout_button")
                ) {
                    Icon(
                        imageVector = if (layoutMode == FileLayoutMode.LIST) {
                            Icons.Filled.GridView
                        } else {
                            Icons.AutoMirrored.Filled.ViewList
                        },
                        contentDescription = if (layoutMode == FileLayoutMode.LIST) "Switch to grid" else "Switch to list",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                Box {
                    IconButton(
                        onClick = { sortMenuExpanded = true },
                        modifier = Modifier.testTag("category_sort_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SwapVert,
                            contentDescription = "Sort files",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        MediaSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = option.label,
                                        color = if (sort == option) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        fontWeight = if (sort == option) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    sort = option
                                    sortMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onImportClick,
                    modifier = Modifier.testTag("category_add_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Add media",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (kind == MediaKind.AUDIO) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !showVoiceRecordings,
                            onClick = { showVoiceRecordings = false },
                            label = { Text("Songs · $songCount") },
                            modifier = Modifier.testTag("music_songs_section")
                        )
                        FilterChip(
                            selected = showVoiceRecordings,
                            onClick = { showVoiceRecordings = true },
                            label = { Text("Device recordings · $voiceRecordingCount") },
                            modifier = Modifier.testTag("music_voice_recordings_section")
                        )
                    }
                    Text(
                        text = if (showVoiceRecordings) {
                            "Only recordings saved by a recorder app are shown."
                        } else {
                            "Songs and audio files only. Messaging-app voice notes are excluded."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            MediaFilterChipRow(
                selectedFilter = activeFilter,
                onSelectFilter = { activeFilter = it }
            )

            if (displayItems.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable { onOpenMedia(displayItems, 0) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("category_play_all_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (showVoiceRecordings) "Play recordings (${displayItems.size})" else "Play all (${displayItems.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (displayItems.size > 1) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { onOpenMedia(displayItems.shuffled(), 0) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("category_shuffle_all_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shuffle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Shuffle",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            if (displayItems.isEmpty()) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (kind == MediaKind.VIDEO) Icons.Filled.Movie else Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = when {
                            showVoiceRecordings && voiceRecordingCount == 0 -> "No voice recordings found"
                            query.isEmpty() && activeFilter == MediaFilter.ALL && !showVoiceRecordings -> "No $title yet"
                            else -> "No matches"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = when {
                            showVoiceRecordings -> "Voice notes and recordings are kept separate from your music library."
                            query.isEmpty() && activeFilter == MediaFilter.ALL -> "Add files to your local library to see them here."
                            else -> "Try clearing your filter or searching another name."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (query.isEmpty() && activeFilter == MediaFilter.ALL && !showVoiceRecordings) {
                        Spacer(modifier = Modifier.height(20.dp))
                        Button(
                            onClick = onImportClick,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("category_empty_add_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add media")
                        }
                    }
                }
            } else if (layoutMode == FileLayoutMode.GRID) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 168.dp),
                    modifier = Modifier
                        .widthIn(max = 960.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    gridItemsIndexed(visibleItems, key = { _, item -> "grid_${item.id}" }) { idx, item ->
                        MediaGridCard(
                            item = item,
                            onTap = { onOpenMedia(displayItems, idx) },
                            onFavorite = { onToggleFavorite(item.id) },
                            thumbnailLoader = thumbnailLoader
                        )
                    }
                    if (displayItems.size > visibleItems.size) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                TextButton(onClick = { visibleLimit += 150 }) {
                                    Text("Show more (${displayItems.size - visibleItems.size} remaining)")
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 840.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(visibleItems, key = { _, item -> item.id }) { idx, item ->
                        MediaTile(
                            item = item,
                            onTap = { onOpenMedia(displayItems, idx) },
                            onFavorite = { onToggleFavorite(item.id) },
                            onMenuAction = onMenuAction?.let { handler ->
                                { action -> handler(item, action) }
                            },
                            thumbnailLoader = thumbnailLoader
                        )
                    }
                    if (displayItems.size > visibleItems.size) {
                        item {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                TextButton(onClick = { visibleLimit += 150 }) {
                                    Text("Show more (${displayItems.size - visibleItems.size} remaining)")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
