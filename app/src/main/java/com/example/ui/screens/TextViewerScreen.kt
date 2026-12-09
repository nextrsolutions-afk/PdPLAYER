package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DocumentHelper
import com.example.data.LoadedTextContent
import com.example.data.TextEncodingOption
import com.example.model.FileEntry
import com.example.model.formatBytes
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TextViewerScreen(
    entry: FileEntry,
    uri: Uri,
    isRtf: Boolean,
    onToast: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var encoding by remember { mutableStateOf(TextEncodingOption.AUTO) }
    var encodingMenuOpen by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf<LoadedTextContent?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var activeMatchIdx by remember { mutableIntStateOf(0) }

    BackHandler { onClose() }

    LaunchedEffect(uri, encoding) {
        loading = true
        error = null
        try {
            loaded = withContext(Dispatchers.IO) {
                DocumentHelper.readTextFromUri(context, uri, encoding, isRtf = isRtf)
            }
        } catch (e: Exception) {
            error = e.message ?: "Could not read text document."
        } finally {
            loading = false
        }
    }

    val lines by produceState<List<String>>(initialValue = emptyList(), key1 = loaded) {
        val text = loaded?.text
        value = if (text == null) {
            emptyList()
        } else {
            withContext(Dispatchers.Default) { text.split('\n') }
        }
    }

    val matchingLineIndices by produceState<List<Int>>(initialValue = emptyList(), key1 = lines, key2 = query) {
        value = if (query.isBlank() || lines.isEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.Default) {
                lines.mapIndexedNotNull { index, line ->
                    if (line.contains(query, ignoreCase = true)) index else null
                }
            }
        }
    }

    LaunchedEffect(matchingLineIndices) {
        activeMatchIdx = 0
        if (matchingLineIndices.isNotEmpty()) {
            listState.animateScrollToItem(matchingLineIndices.first())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("text_viewer_close_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }

                    if (searching) {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            decorationBox = { inner ->
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (query.isEmpty()) {
                                        Text(
                                            text = "Find in document",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    inner()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (matchingLineIndices.isNotEmpty()) {
                            Text(
                                text = "${activeMatchIdx + 1}/${matchingLineIndices.size}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(onClick = {
                                val prev = if (activeMatchIdx <= 0) matchingLineIndices.lastIndex else activeMatchIdx - 1
                                activeMatchIdx = prev
                                scope.launch { listState.animateScrollToItem(matchingLineIndices[prev]) }
                            }) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous match")
                            }
                            IconButton(onClick = {
                                val next = (activeMatchIdx + 1) % matchingLineIndices.size
                                activeMatchIdx = next
                                scope.launch { listState.animateScrollToItem(matchingLineIndices[next]) }
                            }) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next match")
                            }
                        }
                        IconButton(onClick = {
                            searching = false
                            query = ""
                        }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close search")
                        }
                    } else {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = loaded?.let {
                                "${it.detectedEncoding} · ${formatBytes(it.totalBytes)} · ${lines.size} lines" +
                                    if (it.isRtfExtracted) " · RTF plain-text" else ""
                            } ?: formatBytes(entry.sizeBytes)
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search text")
                        }
                        IconButton(
                            onClick = {
                                val txt = loaded?.text.orEmpty()
                                if (txt.isNotEmpty()) {
                                    clipboard.setText(AnnotatedString(txt))
                                    onToast("Copied document text to clipboard.")
                                }
                            }
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy all text")
                        }
                        Box {
                            IconButton(onClick = { encodingMenuOpen = true }) {
                                Icon(Icons.Filled.Translate, contentDescription = "Select encoding")
                            }
                            DropdownMenu(
                                expanded = encodingMenuOpen,
                                onDismissRequest = { encodingMenuOpen = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                TextEncodingOption.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = option.label,
                                                fontWeight = if (encoding == option) FontWeight.Bold else FontWeight.Normal,
                                                color = if (encoding == option) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        onClick = {
                                            encoding = option
                                            encodingMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (loaded?.truncated == true) {
                    Text(
                        text = "Showing the first 1.5 MB to keep memory usage safe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                error != null -> {
                    Text(
                        text = error ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp)
                    )
                }
                else -> {
                    val highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                    val activeLine = matchingLineIndices.getOrNull(activeMatchIdx)
                    SelectionContainer {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            itemsIndexed(lines) { idx, line ->
                                val isActiveMatchLine = idx == activeLine
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isActiveMatchLine) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                            else MaterialTheme.colorScheme.background
                                        )
                                        .padding(vertical = 2.dp, horizontal = 4.dp)
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.width(42.dp)
                                    )
                                    Text(
                                        text = highlightQuery(line, query, highlightColor),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.weight(1f)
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

private fun highlightQuery(
    line: String,
    query: String,
    highlightBg: androidx.compose.ui.graphics.Color
): AnnotatedString {
    if (query.isBlank()) return AnnotatedString(line)
    return buildAnnotatedString {
        append(line)
        var start = 0
        while (start < line.length) {
            val found = line.indexOf(query, startIndex = start, ignoreCase = true)
            if (found < 0) break
            addStyle(
                style = SpanStyle(background = highlightBg, fontWeight = FontWeight.Bold),
                start = found,
                end = found + query.length
            )
            start = found + query.length
        }
    }
}
