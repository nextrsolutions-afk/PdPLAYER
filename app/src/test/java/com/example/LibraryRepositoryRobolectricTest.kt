package com.example

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.LibraryRepository
import com.example.data.db.PdPlayerDatabase
import com.example.model.FileCategory
import com.example.model.LibraryFolder
import com.example.model.MediaItem
import com.example.model.MediaKind
import com.example.model.PersistedLibraryPayload
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SavedPlaylist
import com.example.model.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryRepositoryRobolectricTest {

    private suspend fun awaitState(
        timeoutMs: Long = 3000L,
        predicate: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            delay(25L)
        }
        assertTrue("Timed out waiting for repository state update", predicate())
    }

    @Test
    fun importFoldersPlaylistsTrashAndStorageScanWorkInRoom() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        ShadowStatFs.registerStats(context.filesDir.absolutePath, 1_000_000, 400_000, 400_000)
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = LibraryRepository(context, db)
            repo.initialize()
            awaitState { repo.state.value.ready }

            val audioFile = File(context.cacheDir, "sample_track.mp3").apply {
                writeBytes(ByteArray(2048) { it.toByte() })
            }
            val docFile = File(context.cacheDir, "notes.pdf").apply {
                writeBytes(ByteArray(1024) { (it + 3).toByte() })
            }

            val summary1 = repo.importUris(listOf(Uri.fromFile(audioFile), Uri.fromFile(docFile)), ROOT_FOLDER_ID)
            assertEquals(2, summary1.importedCount)
            assertEquals(0, summary1.skippedDuplicates)

            // Duplicate import should be skipped
            val summary2 = repo.importUris(listOf(Uri.fromFile(audioFile)), ROOT_FOLDER_ID)
            assertEquals(0, summary2.importedCount)
            assertEquals(1, summary2.skippedDuplicates)

            awaitState { repo.state.value.items.size == 2 }
            val audioItem = repo.state.value.items.first { it.name == "sample_track.mp3" }
            val docItem = repo.state.value.items.first { it.name == "notes.pdf" }
            assertEquals(FileCategory.AUDIO, audioItem.category)
            assertEquals(FileCategory.DOCUMENTS, docItem.category)

            repo.toggleFavorite(audioItem.id)
            awaitState { repo.state.value.items.first { it.id == audioItem.id }.favorite }

            // Create nested folders and move item
            repo.createFolder("Podcasts", ROOT_FOLDER_ID)
            awaitState { repo.state.value.folders.any { it.name == "Podcasts" } }
            val podcasts = repo.state.value.folders.first { it.name == "Podcasts" }
            repo.createFolder("2026", podcasts.id)
            awaitState { repo.state.value.folders.any { it.name == "2026" } }
            val sub = repo.state.value.folders.first { it.name == "2026" }
            repo.moveItems(setOf(audioItem.id), sub.id)
            awaitState { repo.state.value.items.first { it.id == audioItem.id }.folderId == sub.id }

            // Deleting parent folder reparents child folder & items cleanly
            repo.deleteFolder(podcasts.id)
            awaitState { repo.state.value.folders.first { it.id == sub.id }.parentId == ROOT_FOLDER_ID }

            // Playlist creation & item membership
            repo.createPlaylist("Commute", listOf(audioItem.id))
            awaitState { repo.state.value.playlists.size == 1 }
            assertEquals(listOf(audioItem.id), repo.state.value.playlists.first().itemIds)

            // Theme persistence
            repo.setThemeMode(ThemeMode.LIGHT)
            awaitState { repo.state.value.themeMode == ThemeMode.LIGHT }

            // Recycle bin workflow: move to trash -> restore -> permanent delete
            repo.moveToTrash(setOf(audioItem.id))
            awaitState { repo.state.value.items.size == 1 && repo.state.value.trashedItems.size == 1 }
            assertEquals(audioItem.id, repo.state.value.trashedItems.first().id)

            repo.restoreFromTrash(setOf(audioItem.id))
            awaitState { repo.state.value.items.size == 2 && repo.state.value.trashedItems.isEmpty() }

            repo.duplicateItem(audioItem.id)
            awaitState { repo.state.value.items.size == 3 }

            repo.permanentlyDeleteItems(setOf(audioItem.id))
            awaitState { repo.state.value.items.size == 2 }
            assertFalse(repo.state.value.playlists.first().itemIds.contains(audioItem.id))

            // Storage integrity scan & real storage stats
            val scan = repo.runStorageIntegrityScan()
            assertEquals(2, scan.filesFound)
            awaitState { repo.state.value.scanHistory.isNotEmpty() }
            assertTrue(repo.state.value.storageInfo.totalBytes > 0L)
            assertEquals(2, repo.state.value.storageProviders.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun migratesLegacyJsonLibraryIntoRoomPreservingUserData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val mediaDir = File(context.filesDir, "media").apply { mkdirs() }
        File(mediaDir, "legacy_video.mp4").writeBytes(ByteArray(4096) { 7 })

        val legacyPayload = PersistedLibraryPayload(
            items = listOf(
                MediaItem(
                    id = "legacy_1",
                    name = "Family Clip.mp4",
                    storedName = "legacy_video.mp4",
                    kind = MediaKind.VIDEO,
                    sizeBytes = 4096L,
                    folderId = "folder_clips",
                    favorite = true,
                    addedAt = 123456L
                )
            ),
            folders = listOf(
                LibraryFolder(id = ROOT_FOLDER_ID, name = "Library"),
                LibraryFolder(id = "folder_clips", name = "Clips", parentId = ROOT_FOLDER_ID, createdAt = 100L)
            ),
            playlists = listOf(
                SavedPlaylist(id = "pl_1", name = "Favorites Mix", itemIds = listOf("legacy_1"), createdAt = 200L)
            )
        )
        File(context.filesDir, "pd_player_library_v1.json").writeText(Json.encodeToString(legacyPayload))
        context.getSharedPreferences("pd_player_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("pd_player_theme_mode", ThemeMode.LIGHT.name)
            .commit()

        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = LibraryRepository(context, db)
            repo.initialize()
            awaitState { repo.state.value.ready && repo.state.value.items.isNotEmpty() }

            val migratedItem = repo.state.value.items.first()
            assertEquals("legacy_1", migratedItem.id)
            assertEquals("Family Clip.mp4", migratedItem.name)
            assertEquals(FileCategory.VIDEOS, migratedItem.category)
            assertTrue(migratedItem.favorite)
            assertTrue(repo.state.value.folders.any { it.id == "folder_clips" && it.name == "Clips" })
            assertEquals(listOf("legacy_1"), repo.state.value.playlists.first().itemIds)
            assertEquals(ThemeMode.LIGHT, repo.state.value.themeMode)
        } finally {
            db.close()
        }
    }
}
