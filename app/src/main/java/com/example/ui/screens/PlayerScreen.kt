package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.ui.compose.ContentFrame
import com.example.R
import com.example.data.PlaybackGestures
import com.example.model.AspectRatioMode
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.RepeatMode
import com.example.model.SubtitlePosition
import com.example.model.SubtitleStyle
import com.example.model.UserPreferences
import com.example.model.formatDuration
import com.example.ui.MediaTrackOption
import com.example.ui.PlayerUiState
import com.example.ui.components.SubtitleSettingsBottomSheet
import com.example.ui.components.rememberTouchExplorationEnabled
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PdColors
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private val SPEED_OPTIONS = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)

private sealed class GestureOverlayState {
    data class Seek(val deltaMs: Long, val targetMs: Long) : GestureOverlayState()
    data class Brightness(val level: Float) : GestureOverlayState()
    data class Volume(val level: Float) : GestureOverlayState()
    data class Action(val label: String) : GestureOverlayState()
}

@UnstableApi
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: PlayerUiState,
    preferences: UserPreferences,
    controller: MediaController?,
    isInPipMode: Boolean,
    thumbnailLoader: (suspend (MediaItem) -> Bitmap?)? = null,
    onClose: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onStepQueue: (Int) -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onToggleAbLoopPoint: () -> Unit,
    onClearAbLoop: () -> Unit,
    onSetAspectRatio: (AspectRatioMode) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSelectAudioTrack: (MediaTrackOption) -> Unit,
    onSelectEmbeddedSubtitle: (MediaTrackOption) -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onDisableSubtitles: () -> Unit,
    onAdjustSubtitleSync: (Long) -> Unit,
    onResetSubtitleSync: () -> Unit,
    onUpdatePreferences: ((UserPreferences) -> UserPreferences) -> Unit,
    onEnterPip: () -> Unit,
    onAddBookmark: () -> Unit,
    onRetry: () -> Unit,
    onSkipAfterError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val item = state.currentItem ?: return
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val touchExploration = rememberTouchExplorationEnabled()

    var controlsVisible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var isLandscapeFullscreen by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }

    var speedMenuOpen by remember { mutableStateOf(false) }
    var aspectMenuOpen by remember { mutableStateOf(false) }
    var audioTrackMenuOpen by remember { mutableStateOf(false) }
    var moreControlsMenuOpen by remember { mutableStateOf(false) }
    var subtitleSheetOpen by remember { mutableStateOf(false) }
    var queueSheetOpen by remember { mutableStateOf(false) }
    var bookmarkSheetOpen by remember { mutableStateOf(false) }
    var equalizerSheetOpen by remember { mutableStateOf(false) }
    var sleepTimerSheetOpen by remember { mutableStateOf(false) }
    var timerNowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var equalizerInstance by remember { mutableStateOf<Equalizer?>(null) }
    var equalizerUnavailable by remember { mutableStateOf(false) }
    var equalizerEnabled by remember { mutableStateOf(false) }
    var equalizerBandLevels by remember { mutableStateOf<List<Float>>(emptyList()) }

    var gestureOverlay by remember { mutableStateOf<GestureOverlayState?>(null) }
    var dragSeekTargetMs by remember { mutableStateOf<Long?>(null) }
    var dragSeekStartMs by remember { mutableStateOf(0L) }
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }

    var brightnessLevel by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it in 0f..1f } ?: 0.75f
        )
    }
    var volumeLevel by remember {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableFloatStateOf(curVol.toFloat() / maxVol.toFloat())
    }

    val isAudio = item.kind == MediaKind.AUDIO
    val artworkBitmap by produceState<Bitmap?>(initialValue = null, item.id, isAudio, thumbnailLoader) {
        value = if (isAudio && thumbnailLoader != null) thumbnailLoader(item) else null
    }

    DisposableEffect(state.audioSessionId) {
        var created: Equalizer? = null
        if (state.audioSessionId > 0) {
            created = runCatching { Equalizer(0, state.audioSessionId) }.getOrNull()
            equalizerInstance = created
            equalizerUnavailable = created == null
            if (created != null) {
                equalizerEnabled = runCatching { created.enabled }.getOrDefault(false)
                equalizerBandLevels = (0 until created.numberOfBands.toInt()).map { band ->
                    runCatching { created.getBandLevel(band.toShort()).toFloat() }.getOrDefault(0f)
                }
            }
        } else {
            equalizerInstance = null
            equalizerUnavailable = false
            equalizerEnabled = false
            equalizerBandLevels = emptyList()
        }
        onDispose {
            runCatching { created?.release() }
            if (equalizerInstance === created) equalizerInstance = null
        }
    }

    LaunchedEffect(state.sleepTimerEndAtMs) {
        while (state.sleepTimerEndAtMs != null) {
            timerNowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    // Auto-hide gesture indicator
    LaunchedEffect(gestureOverlay) {
        if (gestureOverlay != null && dragSeekTargetMs == null) {
            delay(900L)
            gestureOverlay = null
        }
    }

    // Auto-hide playback controls during active video playback (unless TalkBack or menu is active)
    LaunchedEffect(
        controlsVisible,
        state.isPlaying,
        locked,
        scrubMs,
        speedMenuOpen,
        aspectMenuOpen,
        audioTrackMenuOpen,
        moreControlsMenuOpen,
        subtitleSheetOpen,
        queueSheetOpen,
        bookmarkSheetOpen,
        equalizerSheetOpen,
        sleepTimerSheetOpen,
        isAudio,
        touchExploration
    ) {
        if (controlsVisible &&
            !isAudio &&
            state.isPlaying &&
            !locked &&
            scrubMs == null &&
            !speedMenuOpen &&
            !aspectMenuOpen &&
            !audioTrackMenuOpen &&
            !moreControlsMenuOpen &&
            !subtitleSheetOpen &&
            !queueSheetOpen &&
            !bookmarkSheetOpen &&
            !equalizerSheetOpen &&
            !touchExploration
        ) {
            delay(3500L)
            controlsVisible = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.attributes = activity?.window?.attributes?.apply {
                screenBrightness = -1f
            }
        }
    }

    BackHandler(enabled = !isInPipMode) {
        onClose()
    }

    val displayedPosMs = scrubMs ?: state.positionMs
    val maxMs = state.durationMs.coerceAtLeast(1L)
    val pipSupported = !isAudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { surfaceSize = it }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (keyEvent.key == Key.Escape) {
                    onClose()
                    return@onPreviewKeyEvent true
                }
                if (locked) return@onPreviewKeyEvent false
                when (keyEvent.key) {
                    Key.Spacebar -> {
                        onTogglePlayPause()
                        true
                    }
                    Key.DirectionLeft -> {
                        val target = PlaybackGestures.seekTargetForTap(state.positionMs, state.durationMs, -10)
                        onSeekTo(target)
                        gestureOverlay = GestureOverlayState.Action("−10 seconds")
                        true
                    }
                    Key.DirectionRight -> {
                        val target = PlaybackGestures.seekTargetForTap(state.positionMs, state.durationMs, 10)
                        onSeekTo(target)
                        gestureOverlay = GestureOverlayState.Action("+10 seconds")
                        true
                    }
                    Key.L -> {
                        locked = !locked
                        controlsVisible = !locked
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(locked, state.isLoading, state.errorMessage, isInPipMode) {
                if (locked || state.isLoading || state.errorMessage != null || isInPipMode) return@pointerInput
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                    },
                    onDoubleTap = { offset ->
                        val width = surfaceSize.width.toFloat().coerceAtLeast(1f)
                        when {
                            offset.x < width * 0.34f -> {
                                val target = PlaybackGestures.seekTargetForTap(state.positionMs, state.durationMs, -10)
                                onSeekTo(target)
                                gestureOverlay = GestureOverlayState.Action("−10 seconds")
                            }
                            offset.x > width * 0.66f -> {
                                val target = PlaybackGestures.seekTargetForTap(state.positionMs, state.durationMs, 10)
                                onSeekTo(target)
                                gestureOverlay = GestureOverlayState.Action("+10 seconds")
                            }
                            else -> {
                                val wasPlaying = state.isPlaying
                                onTogglePlayPause()
                                gestureOverlay = GestureOverlayState.Action(if (wasPlaying) "Paused" else "Playing")
                            }
                        }
                    }
                )
            }
            .pointerInput(locked, state.isLoading, state.errorMessage, isInPipMode) {
                if (locked || state.isLoading || state.errorMessage != null || isInPipMode) return@pointerInput
                var dragMode = 0 // 0=undecided, 1=horizontal, 2=vertical
                var totalDx = 0f
                var totalDy = 0f
                var startPos = 0L
                var isBrightnessSide = true
                var startLevel = 0f

                detectDragGestures(
                    onDragStart = { startOffset ->
                        dragMode = 0
                        totalDx = 0f
                        totalDy = 0f
                        startPos = state.positionMs
                        val width = surfaceSize.width.toFloat().coerceAtLeast(1f)
                        isBrightnessSide = startOffset.x < width / 2f
                        startLevel = if (isBrightnessSide) brightnessLevel else volumeLevel
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        totalDx += dragAmount.x
                        totalDy += dragAmount.y
                        if (dragMode == 0) {
                            if (abs(totalDx) < 18f && abs(totalDy) < 18f) return@detectDragGestures
                            dragMode = if (abs(totalDx) >= abs(totalDy)) 1 else 2
                            if (dragMode == 1) {
                                dragSeekStartMs = startPos
                            }
                        }
                        if (dragMode == 1) {
                            val target = PlaybackGestures.seekTargetForDrag(
                                positionMs = startPos,
                                durationMs = state.durationMs,
                                dragDeltaX = totalDx,
                                screenWidth = surfaceSize.width.toFloat()
                            )
                            dragSeekTargetMs = target
                            gestureOverlay = GestureOverlayState.Seek(
                                deltaMs = target - dragSeekStartMs,
                                targetMs = target
                            )
                        } else if (dragMode == 2) {
                            val level = PlaybackGestures.levelForVerticalDrag(
                                startLevel = startLevel,
                                dragDeltaY = totalDy,
                                screenHeight = surfaceSize.height.toFloat()
                            )
                            if (isBrightnessSide) {
                                val clamped = level.coerceIn(0.15f, 1.0f)
                                brightnessLevel = clamped
                                activity?.window?.attributes = activity?.window?.attributes?.apply {
                                    screenBrightness = clamped
                                }
                                gestureOverlay = GestureOverlayState.Brightness(clamped)
                            } else {
                                volumeLevel = level
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val targetVol = (level * maxVol).roundToInt().coerceIn(0, maxVol)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                gestureOverlay = GestureOverlayState.Volume(level)
                            }
                        }
                    },
                    onDragEnd = {
                        if (dragMode == 1 && dragSeekTargetMs != null) {
                            onSeekTo(dragSeekTargetMs!!)
                        }
                        dragSeekTargetMs = null
                        if (dragMode == 1) gestureOverlay = null
                    },
                    onDragCancel = {
                        dragSeekTargetMs = null
                        gestureOverlay = null
                    }
                )
            }
    ) {
        // Video / Audio surface
        if (isAudio) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(164.dp)
                            .clip(RoundedCornerShape(32.dp))
                            .background(PdColors.MintDark.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (artworkBitmap != null) {
                            Image(
                                bitmap = artworkBitmap!!.asImageBitmap(),
                                contentDescription = "Album artwork for ${item.displayTitle}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = "Audio playback",
                                tint = PdColors.MintDark,
                                modifier = Modifier.size(64.dp)
                            )
                        }
                    }
                    if (!controlsVisible || item.artist != null) {
                        Text(
                            text = item.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subInfo = listOfNotNull(item.artist, item.album).joinToString(" · ")
                        if (subInfo.isNotEmpty()) {
                            Text(
                                text = subInfo,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.68f),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        } else if (controller != null) {
            val frameModifier = when (state.aspectRatioMode) {
                AspectRatioMode.RATIO_16_9 -> Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                AspectRatioMode.RATIO_4_3 -> Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                else -> Modifier.fillMaxSize()
            }
            val frameScale = when (state.aspectRatioMode) {
                AspectRatioMode.FIT -> ContentScale.Fit
                AspectRatioMode.FILL -> ContentScale.Crop
                AspectRatioMode.RATIO_16_9,
                AspectRatioMode.RATIO_4_3,
                AspectRatioMode.STRETCH -> ContentScale.FillBounds
            }
            ContentFrame(
                player = controller,
                modifier = frameModifier,
                contentScale = frameScale
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Movie,
                    contentDescription = null,
                    tint = PdColors.MintDark,
                    modifier = Modifier.size(72.dp)
                )
            }
        }

        // Loading indicator
        if (state.isLoading && state.errorMessage == null && !isInPipMode) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = PdColors.MintDark,
                    strokeWidth = 3.dp
                )
            }
        }

        // Error overlay with recovery actions
        if (state.errorMessage != null && !isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.90f))
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 420.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = PdColors.MintDark,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = stringResource(R.string.playback_failed),
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White
                    )
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PdColors.MintDark.copy(alpha = 0.22f),
                                contentColor = PdColors.MintDark
                            ),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(stringResource(R.string.try_again))
                        }
                        if (state.currentIndex < state.queue.lastIndex) {
                            Button(
                                onClick = onSkipAfterError,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PdColors.DarkSurfaceHigh,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text("Next item")
                            }
                        }
                        TextButton(onClick = onClose) {
                            Text(stringResource(R.string.close), color = Color.White.copy(alpha = 0.85f))
                        }
                    }
                }
            }
        }

        // Unified subtitle overlay (external SRT/VTT or embedded Media3 CueGroup)
        val activeSub = state.activeSubtitleText
        if (activeSub != null && state.errorMessage == null && !isInPipMode) {
            val subAlignment = when (preferences.subtitlePosition) {
                SubtitlePosition.TOP -> Alignment.TopCenter
                SubtitlePosition.MIDDLE -> Alignment.Center
                SubtitlePosition.BOTTOM -> Alignment.BottomCenter
            }
            val topPad = if (preferences.subtitlePosition == SubtitlePosition.TOP && controlsVisible && !locked) 76.dp else 28.dp
            val bottomPad = if (preferences.subtitlePosition == SubtitlePosition.BOTTOM && controlsVisible && !locked) 148.dp else 32.dp
            val bgColor = when (preferences.subtitleStyle) {
                SubtitleStyle.BOX -> Color.Black.copy(alpha = 0.74f)
                SubtitleStyle.HIGH_CONTRAST -> Color.Black.copy(alpha = 0.94f)
                SubtitleStyle.OUTLINE -> Color.Transparent
            }
            val textColor = when (preferences.subtitleStyle) {
                SubtitleStyle.HIGH_CONTRAST -> Color(0xFFFDE047)
                else -> Color.White
            }
            val baseFontSize = 17f * preferences.subtitleSize.scale

            Box(
                modifier = Modifier
                    .align(subAlignment)
                    .padding(start = 20.dp, end = 20.dp, top = topPad, bottom = bottomPad)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bgColor)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = activeSub,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = baseFontSize.sp,
                        lineHeight = (baseFontSize * 1.35f).sp,
                        fontWeight = FontWeight.SemiBold,
                        shadow = if (preferences.subtitleStyle == SubtitleStyle.OUTLINE) {
                            Shadow(color = Color.Black, blurRadius = 6f)
                        } else {
                            null
                        }
                    ),
                    color = textColor,
                    textAlign = TextAlign.Center
                )
            }
        }

    if (state.abLoopStartMs != null) {
        val loopLabel = if (state.abLoopEndMs == null) {
            "A point: " + formatDuration(state.abLoopStartMs) + " · Set B after this point."
        } else {
            "A-B loop: " + formatDuration(state.abLoopStartMs) + " – " + formatDuration(state.abLoopEndMs)
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 76.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.82f))
                .clickable(onClick = onClearAbLoop)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("player_ab_loop_status")
        ) {
            Text(loopLabel + " · Tap to clear", color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }

        // Gesture feedback overlay pill
        if (gestureOverlay != null && !isInPipMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(horizontal = 22.dp, vertical = 14.dp)
            ) {
                when (val g = gestureOverlay) {
                    is GestureOverlayState.Seek -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (g.deltaMs < 0L) Icons.Filled.FastRewind else Icons.Filled.FastForward,
                                contentDescription = null,
                                tint = PdColors.MintDark
                            )
                            Column {
                                Text(
                                    text = "${if (g.deltaMs < 0L) "−" else "+"}${formatDuration(abs(g.deltaMs))}",
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    color = Color.White
                                )
                                Text(
                                    text = formatDuration(g.targetMs),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = Color.White.copy(alpha = 0.7f)
                                )
                            }
                        }
                    }
                    is GestureOverlayState.Brightness -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.BrightnessHigh,
                                contentDescription = null,
                                tint = PdColors.MintDark
                            )
                            Column(modifier = Modifier.width(120.dp)) {
                                Text(
                                    text = "Brightness ${(g.level * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { g.level.coerceIn(0f, 1f) },
                                    color = PdColors.MintDark,
                                    trackColor = Color.White.copy(alpha = 0.25f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                )
                            }
                        }
                    }
                    is GestureOverlayState.Volume -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = null,
                                tint = PdColors.MintDark
                            )
                            Column(modifier = Modifier.width(120.dp)) {
                                Text(
                                    text = "Volume ${(g.level * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { g.level.coerceIn(0f, 1f) },
                                    color = PdColors.MintDark,
                                    trackColor = Color.White.copy(alpha = 0.25f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                )
                            }
                        }
                    }
                    is GestureOverlayState.Action -> {
                        Text(
                            text = g.label,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                    null -> {}
                }
            }
        }

        // Locked unlock trigger
        if (locked && !state.isLoading && state.errorMessage == null && !isInPipMode) {
            IconButton(
                onClick = {
                    locked = false
                    controlsVisible = true
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(20.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.18f))
                    .testTag("player_unlock_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.LockOpen,
                    contentDescription = "Unlock controls",
                    tint = Color.White
                )
            }
        }

        // Controls Overlay
        AnimatedVisibility(
            visible = controlsVisible && !locked && !state.isLoading && state.errorMessage == null && !isInPipMode,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.44f))
                    .windowInsetsPadding(WindowInsets.safeDrawing),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Compact toolbar: primary actions stay visible; secondary actions live in overflow.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("player_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close player",
                            tint = Color.White
                        )
                    }

                    Text(
                        text = item.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    )

                    Box {
                        IconButton(
                            onClick = { moreControlsMenuOpen = true },
                            modifier = Modifier.testTag("player_more_controls_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More playback controls",
                                tint = Color.White
                            )
                        }
                        DropdownMenu(
                            expanded = moreControlsMenuOpen,
                            onDismissRequest = { moreControlsMenuOpen = false },
                            containerColor = PdColors.DarkSurfaceOverlay
                        ) {
                            DropdownMenuItem(
                                text = { Text("Playback bookmarks", color = Color.White) },
                                modifier = Modifier.testTag("player_bookmarks_button"),
                                onClick = {
                                    moreControlsMenuOpen = false
                                    bookmarkSheetOpen = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Audio equalizer", color = Color.White) },
                                modifier = Modifier.testTag("player_equalizer_button"),
                                onClick = {
                                    moreControlsMenuOpen = false
                                    equalizerSheetOpen = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Sleep timer", color = Color.White) },
                                modifier = Modifier.testTag("player_sleep_timer_button"),
                                onClick = {
                                    moreControlsMenuOpen = false
                                    sleepTimerSheetOpen = true
                                }
                            )
                            if (state.audioTracks.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Audio tracks", color = Color.White) },
                                    modifier = Modifier.testTag("player_audio_tracks_button"),
                                    onClick = {
                                        moreControlsMenuOpen = false
                                        audioTrackMenuOpen = true
                                    }
                                )
                            }
                            if (!isAudio) {
                                DropdownMenuItem(
                                    text = { Text("Subtitles and captions", color = Color.White) },
                                    modifier = Modifier.testTag("player_subtitles_button"),
                                    onClick = {
                                        moreControlsMenuOpen = false
                                        subtitleSheetOpen = true
                                    }
                                )
                            }
                            if (state.queue.size > 1) {
                                DropdownMenuItem(
                                    text = { Text("Playback queue", color = Color.White) },
                                    modifier = Modifier.testTag("player_queue_button"),
                                    onClick = {
                                        moreControlsMenuOpen = false
                                        queueSheetOpen = true
                                    }
                                )
                            }
                            if (pipSupported) {
                                DropdownMenuItem(
                                    text = { Text("Picture-in-Picture", color = Color.White) },
                                    modifier = Modifier.testTag("player_pip_button"),
                                    onClick = {
                                        moreControlsMenuOpen = false
                                        onEnterPip()
                                    }
                                )
                            }
                            if (!isAudio) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (isLandscapeFullscreen) "Exit landscape fullscreen" else "Landscape fullscreen",
                                            color = Color.White
                                        )
                                    },
                                    modifier = Modifier.testTag("player_fullscreen_button"),
                                    onClick = {
                                        moreControlsMenuOpen = false
                                        isLandscapeFullscreen = !isLandscapeFullscreen
                                        activity?.requestedOrientation = if (isLandscapeFullscreen) {
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        } else {
                                            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                        }
                                    }
                                )
                            }
                        }
                        if (state.audioTracks.isNotEmpty()) {
                            DropdownMenu(
                                expanded = audioTrackMenuOpen,
                                onDismissRequest = { audioTrackMenuOpen = false },
                                containerColor = PdColors.DarkSurfaceOverlay
                            ) {
                                state.audioTracks.forEach { track ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = track.label,
                                                    color = if (track.isSelected) PdColors.MintDark else Color.White,
                                                    fontWeight = if (track.isSelected) FontWeight.Bold else FontWeight.Normal
                                                )
                                                if (track.detail.isNotEmpty() || !track.isSupported) {
                                                    Text(
                                                        text = if (!track.isSupported) "${track.detail} (Unsupported)" else track.detail,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = Color.White.copy(alpha = 0.65f)
                                                    )
                                                }
                                            }
                                        },
                                        enabled = track.isSupported,
                                        onClick = {
                                            audioTrackMenuOpen = false
                                            onSelectAudioTrack(track)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            locked = true
                            controlsVisible = false
                        },
                        modifier = Modifier
                            .semantics { stateDescription = if (locked) "Locked" else "Unlocked" }
                            .testTag("player_lock_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Lock controls",
                            tint = Color.White
                        )
                    }
                }

                // Center Transport Controls (supports queue prev/next for BOTH video & audio)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.queue.size > 1) {
                        IconButton(
                            onClick = { onStepQueue(-1) },
                            enabled = state.currentIndex > 0,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("player_prev_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SkipPrevious,
                                contentDescription = "Previous",
                                tint = Color.White.copy(alpha = if (state.currentIndex > 0) 1f else 0.35f),
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    if (!isAudio) {
                        IconButton(
                            onClick = {
                                val target = PlaybackGestures.seekTargetForTap(state.positionMs, state.durationMs, -10)
                                onSeekTo(target)
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Replay10,
                                contentDescription = "Rewind 10 seconds",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(PdColors.MintDark)
                            .clickable(onClick = onTogglePlayPause)
                            .testTag("player_play_pause_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = PdColors.DarkBg,
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    if (!isAudio) {
                        IconButton(
                            onClick = {
                                val target = PlaybackGestures.seekTargetForTap(state.positionMs, state.durationMs, 10)
                                onSeekTo(target)
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Forward10,
                                contentDescription = "Forward 10 seconds",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    if (state.queue.size > 1) {
                        IconButton(
                            onClick = { onStepQueue(1) },
                            enabled = state.currentIndex < state.queue.lastIndex,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("player_next_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SkipNext,
                                contentDescription = "Next",
                                tint = Color.White.copy(alpha = if (state.currentIndex < state.queue.lastIndex) 1f else 0.35f),
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }

                // Bottom Scrubber & Controls
                Column(
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Slider(
                        value = displayedPosMs.coerceAtMost(maxMs).toFloat(),
                        onValueChange = { scrubMs = it.toLong() },
                        onValueChangeFinished = {
                            scrubMs?.let { onSeekTo(it) }
                            scrubMs = null
                        },
                        valueRange = 0f..maxMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = PdColors.MintDark,
                            activeTrackColor = PdColors.MintDark,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("player_seek_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatDuration(displayedPosMs),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color.White.copy(alpha = 0.8f)
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(
                                onClick = onToggleAbLoopPoint,
                                modifier = Modifier.testTag("player_ab_loop_button")
                            ) {
                                Text(
                                    text = when {
                                        state.abLoopStartMs != null && state.abLoopEndMs != null -> "A-B"
                                        state.abLoopStartMs != null -> "A…"
                                        else -> "A-B"
                                    },
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (state.abLoopStartMs != null) PdColors.MintDark else Color.White.copy(alpha = 0.75f)
                                )
                            }
                            IconButton(
                                onClick = onToggleShuffle,
                                modifier = Modifier
                                    .semantics { stateDescription = if (state.shuffleEnabled) "On" else "Off" }
                                    .testTag("player_shuffle_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Shuffle,
                                    contentDescription = "Shuffle",
                                    tint = if (state.shuffleEnabled) PdColors.MintDark else Color.White.copy(alpha = 0.7f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Box {
                                TextButton(
                                    onClick = { speedMenuOpen = true },
                                    modifier = Modifier.testTag("player_speed_button")
                                ) {
                                    Text(
                                        text = "${state.speed}×",
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                                        color = Color.White
                                    )
                                }
                                DropdownMenu(
                                    expanded = speedMenuOpen,
                                    onDismissRequest = { speedMenuOpen = false },
                                    containerColor = PdColors.DarkSurfaceOverlay
                                ) {
                                    SPEED_OPTIONS.forEach { opt ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "${opt}×",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    color = if (state.speed == opt) PdColors.MintDark else Color.White,
                                                    fontWeight = if (state.speed == opt) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            onClick = {
                                                speedMenuOpen = false
                                                onSetSpeed(opt)
                                            }
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = onCycleRepeat,
                                modifier = Modifier
                                    .semantics { stateDescription = state.repeatMode.name }
                                    .testTag("player_repeat_button")
                            ) {
                                Icon(
                                    imageVector = if (state.repeatMode == RepeatMode.ONE) {
                                        Icons.Filled.RepeatOne
                                    } else {
                                        Icons.Filled.Repeat
                                    },
                                    contentDescription = "Repeat mode",
                                    tint = if (state.repeatMode != RepeatMode.OFF) {
                                        PdColors.MintDark
                                    } else {
                                        Color.White.copy(alpha = 0.7f)
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            if (!isAudio) {
                                Box {
                                    TextButton(
                                        onClick = { aspectMenuOpen = true },
                                        modifier = Modifier.testTag("player_aspect_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.AspectRatio,
                                            contentDescription = "Aspect ratio",
                                            tint = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = state.aspectRatioMode.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White.copy(alpha = 0.85f)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = aspectMenuOpen,
                                        onDismissRequest = { aspectMenuOpen = false },
                                        containerColor = PdColors.DarkSurfaceOverlay
                                    ) {
                                        AspectRatioMode.entries.forEach { mode ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = mode.label,
                                                        color = if (state.aspectRatioMode == mode) PdColors.MintDark else Color.White,
                                                        fontWeight = if (state.aspectRatioMode == mode) FontWeight.Bold else FontWeight.Normal
                                                    )
                                                },
                                                onClick = {
                                                    aspectMenuOpen = false
                                                    onSetAspectRatio(mode)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = formatDuration(state.durationMs),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }
    }

    if (subtitleSheetOpen) {
        SubtitleSettingsBottomSheet(
            playerState = state,
            preferences = preferences,
            onDismiss = { subtitleSheetOpen = false },
            onPickExternalSubtitle = onPickExternalSubtitle,
            onSelectEmbeddedSubtitle = onSelectEmbeddedSubtitle,
            onDisableSubtitles = onDisableSubtitles,
            onAdjustSync = onAdjustSubtitleSync,
            onResetSync = onResetSubtitleSync,
            onUpdatePreferences = onUpdatePreferences
        )
    }

    if (sleepTimerSheetOpen) {
        val remainingSeconds = state.sleepTimerEndAtMs?.let {
            ((it - timerNowMs) / 1_000L).coerceAtLeast(0L)
        }
        ModalBottomSheet(
            onDismissRequest = { sleepTimerSheetOpen = false },
            containerColor = PdColors.DarkSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Sleep timer",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = PdColors.DarkTextPrimary
                )
                if (remainingSeconds != null) {
                    val minutesLeft = remainingSeconds / 60L
                    val secondsLeft = remainingSeconds % 60L
                    Text(
                        text = "Playback will pause in %d:%02d".format(minutesLeft, secondsLeft),
                        color = PdColors.MintDark,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    TextButton(
                        onClick = {
                            onCancelSleepTimer()
                            sleepTimerSheetOpen = false
                        },
                        modifier = Modifier.fillMaxWidth().testTag("player_cancel_sleep_timer_button")
                    ) {
                        Text("Cancel active timer")
                    }
                } else {
                    Text(
                        text = "Playback pauses automatically when the selected time expires. The timer continues while the player is minimized.",
                        color = PdColors.DarkTextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                listOf(5, 10, 15, 30, 45, 60, 90, 120).forEach { minutes ->
                    TextButton(
                        onClick = {
                            onSetSleepTimer(minutes)
                            sleepTimerSheetOpen = false
                        },
                        modifier = Modifier.fillMaxWidth().testTag("player_sleep_timer_" + minutes + "_minutes")
                    ) {
                        Text("Pause after $minutes minutes")
                    }
                }
            }
        }
    }

    if (bookmarkSheetOpen) {
        val hasBookmarkAtPosition = item.playbackBookmarksMs.any {
            (it - state.positionMs) in -1_500L..1_500L
        }
        ModalBottomSheet(
            onDismissRequest = { bookmarkSheetOpen = false },
            containerColor = PdColors.DarkSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Playback bookmarks",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = PdColors.DarkTextPrimary
                )
                TextButton(
                    onClick = onAddBookmark,
                    modifier = Modifier.fillMaxWidth().testTag("player_add_bookmark_button")
                ) {
                    Text(
                        if (hasBookmarkAtPosition) "Remove bookmark at current position"
                        else "Add bookmark at current position"
                    )
                }
                if (item.playbackBookmarksMs.isEmpty()) {
                    Text(
                        text = "No bookmarks saved for this media yet.",
                        color = PdColors.DarkTextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(item.playbackBookmarksMs) { index, bookmarkMs ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        bookmarkSheetOpen = false
                                        onSeekTo(bookmarkMs)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Bookmarks,
                                    contentDescription = null,
                                    tint = PdColors.MintDark
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Bookmark ${index + 1}",
                                    color = PdColors.DarkTextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = formatDuration(bookmarkMs),
                                    color = PdColors.DarkTextSecondary,
                                    fontFamily = JetBrainsMonoFamily
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (equalizerSheetOpen) {
        val eq = equalizerInstance
        ModalBottomSheet(
            onDismissRequest = { equalizerSheetOpen = false },
            containerColor = PdColors.DarkSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Audio equalizer",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = PdColors.DarkTextPrimary
                )
                when {
                    eq != null -> {
                        TextButton(
                            onClick = {
                                val enabled = !equalizerEnabled
                                val applied = runCatching { eq.enabled = enabled }.isSuccess
                                if (applied) equalizerEnabled = enabled
                            },
                            modifier = Modifier.testTag("equalizer_enable_button")
                        ) {
                            Text(if (equalizerEnabled) "Turn equalizer off" else "Turn equalizer on")
                        }
                        if (eq.numberOfPresets > 0) {
                            Text(
                                text = "Presets",
                                style = MaterialTheme.typography.titleSmall,
                                color = PdColors.DarkTextPrimary
                            )
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp)
                            ) {
                                itemsIndexed((0 until eq.numberOfPresets.toInt()).toList()) { _, preset ->
                                    TextButton(
                                        onClick = {
                                            runCatching {
                                                eq.usePreset(preset.toShort())
                                                equalizerBandLevels = (0 until eq.numberOfBands.toInt()).map {
                                                    eq.getBandLevel(it.toShort()).toFloat()
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = runCatching { eq.getPresetName(preset.toShort()).toString() }
                                                .getOrDefault("Preset ${preset + 1}")
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            text = "Frequency bands",
                            style = MaterialTheme.typography.titleSmall,
                            color = PdColors.DarkTextPrimary
                        )
                        val range = eq.bandLevelRange
                        if (range.size >= 2) {
                            (0 until eq.numberOfBands.toInt()).forEach { band ->
                                val centerHz = runCatching { eq.getCenterFreq(band.toShort()).toInt() }.getOrDefault(0)
                                val label = if (centerHz >= 1000) "${centerHz / 1000} kHz" else "${centerHz} Hz"
                                val level = equalizerBandLevels.getOrNull(band) ?: 0f
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(label, color = PdColors.DarkTextPrimary, modifier = Modifier.weight(1f))
                                        Text(
                                            text = "${level.toInt()} dB",
                                            color = PdColors.DarkTextSecondary,
                                            fontFamily = JetBrainsMonoFamily
                                        )
                                    }
                                    Slider(
                                        value = level,
                                        onValueChange = { value ->
                                            val next = value.roundToInt().toShort()
                                            runCatching { eq.setBandLevel(band.toShort(), next) }
                                            equalizerBandLevels = equalizerBandLevels.toMutableList().also {
                                                while (it.size <= band) it.add(0f)
                                                it[band] = next.toFloat()
                                            }
                                        },
                                        valueRange = range[0].toFloat()..range[1].toFloat(),
                                        enabled = equalizerEnabled
                                    )
                                }
                            }
                        }
                    }
                    equalizerUnavailable -> {
                        Text(
                            text = "This device does not provide a compatible equalizer effect for the current audio session.",
                            color = PdColors.DarkTextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    else -> {
                        Text(
                            text = "Start audio playback to connect the equalizer to its audio session.",
                            color = PdColors.DarkTextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }

    // Playback queue bottom sheet
    if (queueSheetOpen) {
        ModalBottomSheet(
            onDismissRequest = { queueSheetOpen = false },
            containerColor = PdColors.DarkSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "Up next (${state.queue.size})",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PdColors.DarkTextPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(state.queue, key = { idx, q -> "${idx}_${q.id}" }) { idx, qItem ->
                        val active = idx == state.currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (active) PdColors.MintDark.copy(alpha = 0.16f) else Color.Transparent
                                )
                                .clickable {
                                    queueSheetOpen = false
                                    onJumpToQueueIndex(idx)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = if (active) PdColors.MintDark else PdColors.DarkTextSecondary,
                                modifier = Modifier.width(28.dp)
                            )
                            Text(
                                text = qItem.displayTitle,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (active) PdColors.MintDark else PdColors.DarkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}
