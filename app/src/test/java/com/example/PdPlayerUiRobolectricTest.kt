package com.example

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.LibraryState
import com.example.data.SubtitleCue
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.ThemeMode
import com.example.model.UserPreferences
import com.example.ui.LibraryShell
import com.example.ui.LibraryViewModel
import com.example.ui.PlayerUiState
import com.example.ui.screens.FileManagerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MediaCategoryScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.PdPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdPlayerUiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleState(): LibraryState {
        val video = MediaItem(
            id = "v1",
            name = "Sample_Cinema.mp4",
            storedName = "v1.mp4",
            kind = MediaKind.VIDEO,
            sizeBytes = 10_485_760L,
            durationMs = 90_000L,
            resumeMs = 15_000L,
            lastPlayedAt = 1_700_000_000L,
            videoWidth = 1920,
            videoHeight = 1080
        )
        val audio = MediaItem(
            id = "a1",
            name = "Night_Drive.flac",
            storedName = "a1.flac",
            kind = MediaKind.AUDIO,
            sizeBytes = 4_194_304L,
            durationMs = 210_000L,
            title = "Night Drive",
            artist = "Synth Lab",
            album = "Afterhours",
            favorite = true
        )
        return LibraryState(
            ready = true,
            items = listOf(video, audio),
            themeMode = ThemeMode.DARK,
            cacheBytes = 2048L
        )
    }

    @Test
    fun homeSearchFiltersEntireLibraryAndOpensMedia() {
        var openedItem: MediaItem? = null
        val state = sampleState()

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                HomeScreen(
                    state = state,
                    onImportClick = {},
                    onOpenMedia = { queue, idx -> openedItem = queue[idx] },
                    onToggleFavorite = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_search_button").performClick()
        composeRule.onNodeWithTag("home_search_input").performTextInput("Synth")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("media_tile_a1").assertIsDisplayed().performClick()
        assertEquals("a1", openedItem?.id)
    }

    @Test
    fun categoryScreenSupportsLayoutSwitchAndPlayAll() {
        var playedQueueSize = 0
        val state = sampleState()

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                MediaCategoryScreen(
                    state = state,
                    kind = MediaKind.AUDIO,
                    onImportClick = {},
                    onOpenMedia = { queue, _ -> playedQueueSize = queue.size },
                    onToggleFavorite = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Switch to Grid view and verify grid card appears
        composeRule.onNodeWithTag("category_layout_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_grid_card_a1").assertIsDisplayed()

        // Play all button launches queue
        composeRule.onNodeWithTag("category_play_all_button").performClick()
        assertEquals(1, playedQueueSize)
    }

    @Test
    fun musicScreenClearlySeparatesSongsFromDeviceRecordingsAndHidesChatVoiceNotes() {
        val state = LibraryState(
            ready = true,
            items = listOf(
                MediaItem(
                    id = "song",
                    name = "Song.mp3",
                    storedName = "song.mp3",
                    kind = MediaKind.AUDIO,
                    sizeBytes = 1024L,
                    deviceFilePath = "/storage/emulated/0/Music/Song.mp3"
                ),
                MediaItem(
                    id = "rec",
                    name = "recording_001.m4a",
                    storedName = "recording_001.m4a",
                    kind = MediaKind.AUDIO,
                    sizeBytes = 2048L,
                    deviceFilePath = "/storage/emulated/0/Recordings/Voice Recorder/recording_001.m4a"
                ),
                MediaItem(
                    id = "wa",
                    name = "PTT-20261210-WA0001.opus",
                    storedName = "voice.opus",
                    kind = MediaKind.AUDIO,
                    sizeBytes = 512L,
                    deviceFilePath = "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/PTT-20261210-WA0001.opus"
                )
            ),
            themeMode = ThemeMode.DARK
        )

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                MediaCategoryScreen(
                    state = state,
                    kind = MediaKind.AUDIO,
                    onImportClick = {},
                    onOpenMedia = { _, _ -> },
                    onToggleFavorite = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Songs · 1").assertIsDisplayed()
        composeRule.onNodeWithText("Device recordings · 1").assertIsDisplayed()
        composeRule.onNodeWithText("Song.mp3").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("PTT-20261210-WA0001.opus").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("music_voice_recordings_section").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("recording_001.m4a").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("PTT-20261210-WA0001.opus").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun fileManagerTabsAndPlaylistUiWork() {
        val state = sampleState()

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                FileManagerScreen(
                    state = state,
                    onImportClick = {},
                    onOpenMedia = { _, _ -> },
                    onToggleFavorite = {},
                    onCreateFolder = { _, _ -> },
                    onRenameFolder = { _, _ -> },
                    onDeleteFolder = {},
                    onRenameItem = { _, _ -> },
                    onDuplicateItem = {},
                    onMoveItems = { _, _ -> },
                    onDeleteItems = {},
                    onCreatePlaylist = { _, _ -> },
                    onAddToPlaylist = { _, _ -> },
                    onRemoveFromPlaylist = { _, _ -> },
                    onDeletePlaylist = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("file_view_tab_favorites").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_tile_a1").assertIsDisplayed()

        composeRule.onNodeWithTag("file_view_tab_playlists").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No playlists yet").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h640dp")
    fun playerScreenOpensSubtitlesAndLockUnlockControls() {
        val state = sampleState()
        val playerState = PlayerUiState(
            isOpen = true,
            queue = state.items,
            currentIndex = 0,
            isPlaying = false,
            durationMs = 90_000L
        )

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                PlayerScreen(
                    state = playerState,
                    preferences = UserPreferences(),
                    controller = null,
                    isInPipMode = false,
                    onClose = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onAddBookmark = {},
                    onStepQueue = {},
                    onJumpToQueueIndex = {},
                    onSetSpeed = {},
                    onSetSleepTimer = {},
                    onCancelSleepTimer = {},
                    onToggleAbLoopPoint = {},
                    onClearAbLoop = {},
                    onSetAspectRatio = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onSelectAudioTrack = {},
                    onSelectEmbeddedSubtitle = {},
                    onPickExternalSubtitle = {},
                    onDisableSubtitles = {},
                    onAdjustSubtitleSync = {},
                    onResetSubtitleSync = {},
                    onUpdatePreferences = {},
                    onEnterPip = {},
                    onRetry = {},
                    onSkipAfterError = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Lock and unlock controls
        composeRule.onNodeWithTag("player_lock_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_unlock_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Secondary actions remain reachable from the compact-width overflow menu.
        composeRule.onNodeWithTag("player_more_controls_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("player_subtitles_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("subtitle_load_external_button").assertIsDisplayed()
    }

    @Test
    fun playerScreenAdjustsAspectRatioAndSubtitleSync() {
        val state = sampleState()
        var chosenRatio: com.example.model.AspectRatioMode? = null
        var syncDelta = 0L
        val playerState = PlayerUiState(
            isOpen = true,
            queue = state.items,
            currentIndex = 0,
            isPlaying = false,
            durationMs = 90_000L,
            externalSubtitles = listOf(SubtitleCue(0L, 2000L, "Hello")),
            externalSubtitleName = "demo.srt"
        )

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                PlayerScreen(
                    state = playerState,
                    preferences = UserPreferences(),
                    controller = null,
                    isInPipMode = false,
                    onClose = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onAddBookmark = {},
                    onStepQueue = {},
                    onJumpToQueueIndex = {},
                    onSetSpeed = {},
                    onSetSleepTimer = {},
                    onCancelSleepTimer = {},
                    onToggleAbLoopPoint = {},
                    onClearAbLoop = {},
                    onSetAspectRatio = { chosenRatio = it },
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onSelectAudioTrack = {},
                    onSelectEmbeddedSubtitle = {},
                    onPickExternalSubtitle = {},
                    onDisableSubtitles = {},
                    onAdjustSubtitleSync = { syncDelta += it },
                    onResetSubtitleSync = { syncDelta = 0L },
                    onUpdatePreferences = {},
                    onEnterPip = {},
                    onRetry = {},
                    onSkipAfterError = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("player_aspect_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Fill").performClick()
        assertEquals(com.example.model.AspectRatioMode.FILL, chosenRatio)

        composeRule.onNodeWithTag("player_more_controls_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_subtitles_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("subtitle_sync_plus_500")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals(500L, syncDelta)
    }

    @Test
    fun playerScreenErrorRecoveryShowsRetryAndSkipButtons() {
        val state = sampleState()
        var retried = false
        var skipped = false
        val playerState = PlayerUiState(
            isOpen = true,
            queue = state.items,
            currentIndex = 0,
            isPlaying = false,
            durationMs = 90_000L,
            errorMessage = "Codec unsupported on device"
        )

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                PlayerScreen(
                    state = playerState,
                    preferences = UserPreferences(),
                    controller = null,
                    isInPipMode = false,
                    onClose = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onAddBookmark = {},
                    onStepQueue = {},
                    onJumpToQueueIndex = {},
                    onSetSpeed = {},
                    onSetSleepTimer = {},
                    onCancelSleepTimer = {},
                    onToggleAbLoopPoint = {},
                    onClearAbLoop = {},
                    onSetAspectRatio = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onSelectAudioTrack = {},
                    onSelectEmbeddedSubtitle = {},
                    onPickExternalSubtitle = {},
                    onDisableSubtitles = {},
                    onAdjustSubtitleSync = {},
                    onResetSubtitleSync = {},
                    onUpdatePreferences = {},
                    onEnterPip = {},
                    onRetry = { retried = true },
                    onSkipAfterError = { skipped = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Codec unsupported on device").assertIsDisplayed()
        composeRule.onNodeWithText("Try again").performClick()
        composeRule.onNodeWithText("Next item").performClick()
        assertTrue(retried)
        assertTrue(skipped)
    }

    @Test
    fun settingsScreenExposesWorkingCacheThemeAndHistoryActions() {
        val state = sampleState()
        var cacheCleared = false
        var historyCleared = false
        var selectedTheme: ThemeMode? = null

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                SettingsScreen(
                    state = state,
                    onSetThemeMode = { selectedTheme = it },
                    onUpdatePreferences = {},
                    onClearCache = { cacheCleared = true },
                    onClearPlaybackHistory = { historyCleared = true },
                    onSyncLinkedFolders = {},
                    onUnlinkFolder = {},
                    onLinkFolderClick = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("theme_light_button").performClick()
        assertEquals(ThemeMode.LIGHT, selectedTheme)

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_clear_cache_button"))
        composeRule.onNodeWithTag("settings_clear_cache_button").performClick()
        assertTrue(cacheCleared)

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_clear_history_button"))
        composeRule.onNodeWithTag("settings_clear_history_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm").performClick()
        assertTrue(historyCleared)
    }

    @Test
    fun libraryShellNavigatesAcrossAllTabs() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = LibraryViewModel(app, autoConnectMediaController = false)

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                LibraryShell(
                    viewModel = vm,
                    isInPipMode = false,
                    onLaunchPhotoPicker = {},
                    onLaunchFolderCopyPicker = {},
                    onLaunchLinkExternalFolder = {},
                    onLaunchSubtitlePicker = {},
                    onEnterPip = {}
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.libraryState.value.ready
        }
        composeRule.waitForIdle()

        // Validate navigation selection independently of device-specific empty-state content.
        composeRule.onNodeWithTag("nav_tab_videos").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_videos").assertIsSelected()

        composeRule.onNodeWithTag("nav_tab_music").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_music").assertIsSelected()

        composeRule.onNodeWithTag("nav_tab_files").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_files").assertIsSelected()
        composeRule.onNodeWithText("File manager").assertIsDisplayed()

        composeRule.onNodeWithTag("open_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h900dp")
    fun tabletWidthRendersNavigationRailAndNavigates() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = LibraryViewModel(app, autoConnectMediaController = false)

        composeRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                LibraryShell(
                    viewModel = vm,
                    isInPipMode = false,
                    onLaunchPhotoPicker = {},
                    onLaunchFolderCopyPicker = {},
                    onLaunchLinkExternalFolder = {},
                    onLaunchSubtitlePicker = {},
                    onEnterPip = {}
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.libraryState.value.ready
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rail_tab_videos").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No Videos yet").assertIsDisplayed()
    }
}
