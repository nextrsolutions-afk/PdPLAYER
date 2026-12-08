package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.LibraryState
import com.example.data.storage.StorageProviderDescriptor
import com.example.data.storage.StorageProviderKind
import com.example.model.CategoryStats
import com.example.model.DeviceStorageInfo
import com.example.model.FileCategory
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.ThemeMode
import com.example.ui.LibraryShellContent
import com.example.ui.theme.PdColors
import com.example.ui.theme.PdPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdPlayerComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleState(ready: Boolean = true): LibraryState {
        val items = listOf(
            MediaItem(
                id = "vid_1",
                name = "Trailer.mp4",
                storedName = "vid_1.mp4",
                kind = MediaKind.VIDEO,
                category = FileCategory.VIDEOS,
                sizeBytes = 2_048_000L,
                durationMs = 45_000L,
                lastPlayedAt = 10_000L,
                addedAt = 5_000L
            ),
            MediaItem(
                id = "doc_1",
                name = "Guide.pdf",
                storedName = "doc_1.pdf",
                kind = null,
                category = FileCategory.DOCUMENTS,
                sizeBytes = 512_000L,
                addedAt = 4_000L
            ),
            MediaItem(
                id = "apk_1",
                name = "Utility.apk",
                storedName = "apk_1.apk",
                kind = null,
                category = FileCategory.INSTALLATION,
                sizeBytes = 4_096_000L,
                addedAt = 3_000L
            )
        )
        return LibraryState(
            ready = ready,
            items = items,
            trashedItems = listOf(
                MediaItem(
                    id = "trash_1",
                    name = "OldClip.mp3",
                    storedName = "trash_1.mp3",
                    kind = MediaKind.AUDIO,
                    category = FileCategory.AUDIO,
                    sizeBytes = 128_000L,
                    isTrashed = true,
                    trashedAt = 9_000L
                )
            ),
            storageInfo = DeviceStorageInfo(
                totalBytes = 64_000_000_000L,
                usedBytes = 32_000_000_000L,
                availableBytes = 32_000_000_000L,
                libraryPrivateBytes = 6_656_000L,
                trashBytes = 128_000L,
                categoryStats = FileCategory.entries.map { cat ->
                    val matching = items.filter { it.category == cat }
                    CategoryStats(cat, matching.size, matching.sumOf { it.sizeBytes })
                }
            ),
            storageProviders = listOf(
                StorageProviderDescriptor("local", "Internal App Library", "3 private files · 6.5 MB", StorageProviderKind.PRIVATE_LIBRARY, isConnected = true, isAvailableInBuild = true, itemCount = 3),
                StorageProviderDescriptor("saf", "Linked Device Folders", "No external folders linked", StorageProviderKind.SAF_EXTERNAL, isConnected = false, isAvailableInBuild = true, itemCount = 0)
            ),
            themeMode = ThemeMode.DARK
        )
    }

    @Test
    fun themeAppliesPreservedDarkAndLightColorPalettes() {
        var darkBg = androidx.compose.ui.graphics.Color.Unspecified
        var darkPrimary = androidx.compose.ui.graphics.Color.Unspecified
        var lightBg = androidx.compose.ui.graphics.Color.Unspecified
        var lightPrimary = androidx.compose.ui.graphics.Color.Unspecified

        composeTestRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                darkBg = MaterialTheme.colorScheme.background
                darkPrimary = MaterialTheme.colorScheme.primary
            }
            PdPlayerTheme(themeMode = ThemeMode.LIGHT) {
                lightBg = MaterialTheme.colorScheme.background
                lightPrimary = MaterialTheme.colorScheme.primary
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(PdColors.DarkBg, darkBg)
        assertEquals(PdColors.MintDark, darkPrimary)
        assertEquals(PdColors.LightBg, lightBg)
        assertEquals(PdColors.MintLight, lightPrimary)
    }

    @Test
    fun loadingStateRendersSkeletonPlaceholder() {
        composeTestRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                LibraryShellContent(state = sampleState(ready = false))
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_skeleton_loading").assertIsDisplayed()
    }

    @Test
    fun homeDashboardDisplaysAllSevenCategoriesAndUtilitiesNavigateCleanly() {
        composeTestRule.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                LibraryShellContent(state = sampleState())
            }
        }
        composeTestRule.waitForIdle()

        FileCategory.entries.forEach { category ->
            composeTestRule.onNodeWithTag("home_lazy_column")
                .performScrollToNode(hasTestTag("category_card_${category.name.lowercase()}"))
            composeTestRule.onNodeWithTag("category_card_${category.name.lowercase()}").assertExists()
        }
        composeTestRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("home_storage_overview_card"))
        composeTestRule.onNodeWithTag("home_storage_overview_card").assertExists()

        // Navigate to Manage Storage utility & return
        composeTestRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("utility_manage_storage"))
        composeTestRule.onNodeWithTag("utility_manage_storage").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Manage storage").assertIsDisplayed()
        composeTestRule.onNodeWithTag("manage_storage_back").performClick()
        composeTestRule.waitForIdle()

        // Navigate to Recycle Bin utility & verify trashed item + return
        composeTestRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("utility_recycle_bin"))
        composeTestRule.onNodeWithTag("utility_recycle_bin").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Recycle Bin").assertIsDisplayed()
        composeTestRule.onNodeWithText("OldClip.mp3").assertIsDisplayed()
        composeTestRule.onNodeWithTag("recycle_bin_back").performClick()
        composeTestRule.waitForIdle()

        // Navigate to Global Search utility & return
        composeTestRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("utility_search"))
        composeTestRule.onNodeWithTag("utility_search").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("global_search_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("global_search_back").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("home_import_cta_card"))
        composeTestRule.onNodeWithTag("home_import_cta_card").assertExists()
    }

    @Test
    fun bottomNavigationTabsAndStateRestorationPreserveActiveTab() {
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            PdPlayerTheme(themeMode = ThemeMode.DARK) {
                LibraryShellContent(state = sampleState())
            }
        }
        composeTestRule.waitForIdle()

        // Switch through primary navigation destinations
        composeTestRule.onNodeWithTag("nav_tab_my_files").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("File manager").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_documents").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Documents & Archives").assertIsDisplayed()
        composeTestRule.onNodeWithText("Guide.pdf").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_apps").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Apps & Installers").assertIsDisplayed()
        composeTestRule.onNodeWithText("Utility.apk").assertIsDisplayed()

        // Emulate configuration change / activity recreation and verify Apps tab is restored
        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Apps & Installers").assertIsDisplayed()
        composeTestRule.onNodeWithText("Utility.apk").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Appearance").assertIsDisplayed()
    }
}
