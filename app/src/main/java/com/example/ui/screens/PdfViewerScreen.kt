package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.model.FileEntry
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private class PdfRenderSession(
    val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer,
    @Volatile var closed: Boolean = false
)

@Composable
fun PdfViewerScreen(
    entry: FileEntry,
    uri: Uri,
    onSaveReadingState: (Int, List<Int>) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val renderMutex = remember { Mutex() }

    var session by remember(uri) { mutableStateOf<PdfRenderSession?>(null) }
    var pageCount by remember(uri) { mutableIntStateOf(0) }
    var currentPage by remember(entry.id) { mutableIntStateOf(entry.lastPdfPage.coerceAtLeast(0)) }
    var bookmarks by remember(entry.id) { mutableStateOf(entry.pdfBookmarks) }
    var loadError by remember(uri) { mutableStateOf<String?>(null) }
    var pageBitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var renderingPage by remember(uri) { mutableStateOf(true) }

    val pageBitmapCache = remember(uri) {
        object : LruCache<Int, Bitmap>(16 * 1024) { // 16 MB (in KB)
            override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }
    val thumbBitmapCache = remember(uri) { LruCache<Int, Bitmap>(32) }

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var rotationDegrees by remember { mutableFloatStateOf(0f) }
    var fullscreen by remember { mutableStateOf(false) }
    var showThumbnails by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }

    var searching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResultPages by remember { mutableStateOf<List<Int>>(emptyList()) }
    var searchNotice by remember { mutableStateOf<String?>(null) }

    BackHandler {
        onSaveReadingState(currentPage, bookmarks)
        onClose()
    }

    var isDisposedForUri by remember(uri) { mutableStateOf(false) }

    DisposableEffect(uri) {
        isDisposedForUri = false
        onDispose {
            isDisposedForUri = true
            onSaveReadingState(currentPage, bookmarks)
            pageBitmapCache.evictAll()
            thumbBitmapCache.evictAll()
            val toClose = session
            session = null
            if (toClose != null) {
                CoroutineScope(Dispatchers.IO).launch {
                    renderMutex.withLock {
                        toClose.closed = true
                        try { toClose.renderer.close() } catch (_: Exception) {}
                        try { toClose.pfd.close() } catch (_: Exception) {}
                    }
                }
            }
        }
    }

    LaunchedEffect(uri) {
        renderingPage = true
        loadError = null
        val opened = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                if (isDisposedForUri) return@withLock Result.success(null)
                var localPfd: ParcelFileDescriptor? = null
                var localRenderer: PdfRenderer? = null
                try {
                    localPfd = context.contentResolver.openFileDescriptor(uri, "r")
                    if (localPfd == null) {
                        Result.failure(IllegalStateException("Cannot open this PDF file."))
                    } else {
                        localRenderer = PdfRenderer(localPfd)
                        val count = localRenderer.pageCount
                        if (count <= 0) {
                            try { localRenderer.close() } catch (_: Exception) {}
                            try { localPfd.close() } catch (_: Exception) {}
                            Result.failure(IllegalStateException("This PDF document has no pages."))
                        } else {
                            Result.success(PdfRenderSession(localPfd, localRenderer))
                        }
                    }
                } catch (e: Exception) {
                    try { localRenderer?.close() } catch (_: Exception) {}
                    try { localPfd?.close() } catch (_: Exception) {}
                    Result.failure(
                        IllegalStateException(
                            e.message ?: "This PDF could not be rendered (it may be password-protected or corrupted)."
                        )
                    )
                }
            }
        }
        opened.onSuccess { newSession ->
            if (newSession == null) return@onSuccess
            if (isDisposedForUri) {
                CoroutineScope(Dispatchers.IO).launch {
                    renderMutex.withLock {
                        newSession.closed = true
                        try { newSession.renderer.close() } catch (_: Exception) {}
                        try { newSession.pfd.close() } catch (_: Exception) {}
                    }
                }
                return@onSuccess
            }
            val count = newSession.renderer.pageCount
            pageCount = count
            if (currentPage >= count) currentPage = 0
            session = newSession
        }.onFailure { err ->
            loadError = err.message ?: "Cannot open PDF."
            renderingPage = false
        }
    }

    LaunchedEffect(currentPage, bookmarks, pageCount) {
        if (pageCount <= 0) return@LaunchedEffect
        delay(400L)
        onSaveReadingState(currentPage, bookmarks)
    }

    LaunchedEffect(session, currentPage) {
        val activeSession = session ?: return@LaunchedEffect
        if (activeSession.closed || currentPage !in 0 until pageCount) return@LaunchedEffect
        scale = 1f
        offsetX = 0f
        offsetY = 0f

        pageBitmapCache.get(currentPage)?.let { cached ->
            pageBitmap = cached
            renderingPage = false
            return@LaunchedEffect
        }

        renderingPage = true
        val bmp = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                if (activeSession.closed) return@withLock null
                try {
                    activeSession.renderer.openPage(currentPage).use { page ->
                        val maxDim = 1800
                        val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.4f
                        val width = (page.width * 2).coerceIn(600, maxDim)
                        val height = (width * aspect).toInt().coerceIn(400, 2600)
                        try {
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmap
                        } catch (_: OutOfMemoryError) {
                            val fallbackW = (width / 2).coerceAtLeast(320)
                            val fallbackH = (height / 2).coerceAtLeast(320)
                            val bitmap = Bitmap.createBitmap(fallbackW, fallbackH, Bitmap.Config.RGB_565)
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmap
                        }
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }
        if (bmp != null) {
            pageBitmapCache.put(currentPage, bmp)
        }
        pageBitmap = bmp
        renderingPage = false
    }

    fun runPdfTextSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            searchResultPages = emptyList()
            searchNotice = null
            return
        }
        if (Build.VERSION.SDK_INT < 35) {
            searchResultPages = emptyList()
            searchNotice = "In-PDF text search requires Android 15 or newer. Page navigation and bookmarks remain available."
            return
        }
        val activeSession = session ?: return
        scope.launch {
            searchNotice = "Searching…"
            val matches = withContext(Dispatchers.IO) {
                renderMutex.withLock {
                    if (activeSession.closed) return@withLock emptyList()
                    val found = mutableListOf<Int>()
                    for (idx in 0 until pageCount) {
                        if (activeSession.closed) break
                        try {
                            activeSession.renderer.openPage(idx).use { page ->
                                if (Build.VERSION.SDK_INT >= 35) {
                                    val hits = page.searchText(q)
                                    if (hits.isNotEmpty()) found.add(idx)
                                }
                            }
                        } catch (_: Exception) {
                        }
                    }
                    found
                }
            }
            searchResultPages = matches
            searchNotice = if (matches.isEmpty()) {
                "No matches found."
            } else {
                "Found on ${matches.size} ${if (matches.size == 1) "page" else "pages"}"
            }
            if (matches.isNotEmpty() && currentPage !in matches) {
                currentPage = matches.first()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        if (!fullscreen) {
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
                            onClick = {
                                onSaveReadingState(currentPage, bookmarks)
                                onClose()
                            },
                            modifier = Modifier.testTag("pdf_close_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }

                        if (searching) {
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                    runPdfTextSearch(it)
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        if (searchQuery.isEmpty()) {
                                            Text(
                                                text = "Search in PDF",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        inner()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                searching = false
                                searchQuery = ""
                                searchResultPages = emptyList()
                                searchNotice = null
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
                                if (pageCount > 0) {
                                    Text(
                                        text = "Page ${currentPage + 1} of $pageCount",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            IconButton(onClick = { searching = true }) {
                                Icon(Icons.Filled.Search, contentDescription = "Search PDF")
                            }
                            val isBookmarked = currentPage in bookmarks
                            IconButton(onClick = {
                                bookmarks = if (isBookmarked) bookmarks - currentPage else (bookmarks + currentPage).sorted()
                                onSaveReadingState(currentPage, bookmarks)
                            }) {
                                Icon(
                                    imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                    contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark page",
                                    tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(onClick = { showBookmarksDialog = true }) {
                                Icon(Icons.Filled.Bookmarks, contentDescription = "Bookmarks")
                            }
                            IconButton(onClick = { rotationDegrees = (rotationDegrees + 90f) % 360f }) {
                                Icon(Icons.Filled.RotateRight, contentDescription = "Rotate page")
                            }
                            IconButton(onClick = { fullscreen = true }) {
                                Icon(Icons.Filled.Fullscreen, contentDescription = "Fullscreen")
                            }
                        }
                    }

                    if (searchNotice != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = searchNotice ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            if (searchResultPages.isNotEmpty()) {
                                Row {
                                    TextButton(onClick = {
                                        val prev = searchResultPages.lastOrNull { it < currentPage } ?: searchResultPages.last()
                                        currentPage = prev
                                    }) { Text("Prev") }
                                    TextButton(onClick = {
                                        val next = searchResultPages.firstOrNull { it > currentPage } ?: searchResultPages.first()
                                        currentPage = next
                                    }) { Text("Next") }
                                }
                            }
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .onSizeChanged { viewportSize = it }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                scale = 2.2f
                            }
                        },
                        onTap = {
                            if (fullscreen) fullscreen = false
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        if (nextScale > 1f) {
                            val maxX = (viewportSize.width * (nextScale - 1f) / 2f).coerceAtLeast(0f)
                            val maxY = (viewportSize.height * (nextScale - 1f) / 2f).coerceAtLeast(0f)
                            offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                            offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                loadError != null -> {
                    Text(
                        text = loadError ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(24.dp)
                    )
                }
                renderingPage && pageBitmap == null -> {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                pageBitmap != null -> {
                    Image(
                        bitmap = pageBitmap!!.asImageBitmap(),
                        contentDescription = "PDF page ${currentPage + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(if (fullscreen) 0.dp else 12.dp)
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offsetX,
                                translationY = offsetY,
                                rotationZ = rotationDegrees
                            )
                    )
                }
            }

            if (fullscreen) {
                IconButton(
                    onClick = { fullscreen = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                ) {
                    Icon(Icons.Filled.FullscreenExit, contentDescription = "Exit fullscreen")
                }
            }
        }

        if (!fullscreen && pageCount > 0) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    val activeSession = session
                    if (showThumbnails && activeSession != null) {
                        LazyRow(
                            contentPadding = PaddingValues(vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items((0 until pageCount).toList(), key = { it }) { pageIdx ->
                                PdfThumbnailCell(
                                    session = activeSession,
                                    renderMutex = renderMutex,
                                    thumbCache = thumbBitmapCache,
                                    pageIndex = pageIdx,
                                    selected = pageIdx == currentPage,
                                    onClick = { currentPage = pageIdx }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { if (currentPage > 0) currentPage-- },
                            enabled = currentPage > 0
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous page")
                        }
                        if (pageCount > 1) {
                            Slider(
                                value = currentPage.toFloat(),
                                onValueChange = { currentPage = it.toInt().coerceIn(0, pageCount - 1) },
                                valueRange = 0f..(pageCount - 1).toFloat(),
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                        IconButton(
                            onClick = { if (currentPage < pageCount - 1) currentPage++ },
                            enabled = currentPage < pageCount - 1
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next page")
                        }
                        IconButton(onClick = { showThumbnails = !showThumbnails }) {
                            Icon(
                                imageVector = Icons.Filled.GridView,
                                contentDescription = "Page thumbnails",
                                tint = if (showThumbnails) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBookmarksDialog) {
        AlertDialog(
            onDismissRequest = { showBookmarksDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Bookmarked pages") },
            text = {
                if (bookmarks.isEmpty()) {
                    Text(
                        text = "No bookmarks saved for this PDF yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        bookmarks.forEach { pg ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        currentPage = pg.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                                        showBookmarksDialog = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Page ${pg + 1}", fontWeight = FontWeight.Medium)
                                if (pg == currentPage) {
                                    Text("Current", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBookmarksDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun PdfThumbnailCell(
    session: PdfRenderSession,
    renderMutex: Mutex,
    thumbCache: LruCache<Int, Bitmap>,
    pageIndex: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    var bmp by remember(session, pageIndex) { mutableStateOf(thumbCache.get(pageIndex)) }

    LaunchedEffect(session, pageIndex) {
        if (bmp != null || session.closed) return@LaunchedEffect
        val rendered = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                if (session.closed) return@withLock null
                try {
                    session.renderer.openPage(pageIndex).use { page ->
                        val w = 96
                        val h = ((page.height.toFloat() / page.width.coerceAtLeast(1)) * w).toInt().coerceIn(72, 160)
                        val b = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
                        Canvas(b).drawColor(Color.WHITE)
                        page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        b
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }
        if (rendered != null) {
            thumbCache.put(pageIndex, rendered)
            bmp = rendered
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        Box(
            modifier = Modifier
                .width(56.dp)
                .height(74.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp!!.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "${pageIndex + 1}",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
