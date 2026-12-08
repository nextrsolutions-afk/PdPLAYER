package com.example

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.LibraryRepository
import com.example.model.ROOT_FOLDER_ID
import com.example.model.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryRepositoryRobolectricTest {

    @Test
    fun importFoldersPlaylistsAndDuplicateDetectionWork() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repo = LibraryRepository(context)
        repo.initialize()

        // Create temp media file on disk and import via file:// URI
        val sampleFile = File(context.cacheDir, "sample_track.mp3")
        sampleFile.writeBytes(ByteArray(2048) { it.toByte() })

        val summary1 = repo.importUris(listOf(Uri.fromFile(sampleFile)), ROOT_FOLDER_ID)
        assertEquals(1, summary1.importedCount)
        assertEquals(0, summary1.skippedDuplicates)

        // Duplicate import should be skipped
        val summary2 = repo.importUris(listOf(Uri.fromFile(sampleFile)), ROOT_FOLDER_ID)
        assertEquals(0, summary2.importedCount)
        assertEquals(1, summary2.skippedDuplicates)

        val item = repo.state.value.items.first()
        repo.toggleFavorite(item.id)
        assertTrue(repo.state.value.items.first().favorite)

        // Create nested folders and move item
        repo.createFolder("Podcasts", ROOT_FOLDER_ID)
        val podcasts = repo.state.value.folders.first { it.name == "Podcasts" }
        repo.createFolder("2026", podcasts.id)
        val sub = repo.state.value.folders.first { it.name == "2026" }
        repo.moveItems(setOf(item.id), sub.id)
        assertEquals(sub.id, repo.state.value.items.first().folderId)

        // Deleting parent folder reparents child folder & items cleanly
        repo.deleteFolder(podcasts.id)
        assertEquals(ROOT_FOLDER_ID, repo.state.value.folders.first { it.id == sub.id }.parentId)

        // Playlist creation & item membership
        repo.createPlaylist("Commute", listOf(item.id))
        assertEquals(1, repo.state.value.playlists.size)
        assertEquals(listOf(item.id), repo.state.value.playlists.first().itemIds)

        // Theme persistence
        repo.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, repo.state.value.themeMode)

        // Duplicate & delete
        repo.duplicateItem(item.id)
        assertEquals(2, repo.state.value.items.size)
        repo.deleteItems(setOf(item.id))
        assertEquals(1, repo.state.value.items.size)
        assertFalse(repo.state.value.playlists.first().itemIds.contains(item.id))
    }
}
