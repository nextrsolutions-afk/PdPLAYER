package com.example

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.ArchiveManager
import com.example.data.AtomicFileOps
import com.example.data.LibraryRepository
import com.example.data.MediaStorage
import com.example.model.ArchiveConflictStrategy
import com.example.model.FileLayoutMode
import com.example.model.MediaSort
import com.example.model.ROOT_FOLDER_ID
import com.example.model.SubtitlePosition
import com.example.model.SubtitleSize
import com.example.model.SubtitleStyle
import com.example.model.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryRepositoryRobolectricTest {

    @Test
    fun importFoldersPlaylistsAndDuplicateDetectionWork() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repo = LibraryRepository(context)
        repo.initialize()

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

    @Test
    fun preferencesHistoryResetAndCacheCleanupPersist() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repo = LibraryRepository(context)
        repo.initialize()

        val clipFile = File(context.cacheDir, "clip_test.mp4")
        clipFile.writeBytes(ByteArray(4096) { (it * 3).toByte() })
        repo.importUris(listOf(Uri.fromFile(clipFile)), ROOT_FOLDER_ID)
        val item = repo.state.value.items.first()

        // Record playback & resume position
        repo.recordOpened(item.id, durationMs = 120_000L)
        repo.saveResumePosition(item.id, positionMs = 45_000L, force = true)
        assertEquals(45_000L, repo.state.value.items.first().resumeMs)
        assertTrue(repo.state.value.recentlyPlayed.isNotEmpty())

        // Clear playback history keeps file but clears resume & lastPlayedAt
        repo.clearPlaybackHistory()
        val afterClear = repo.state.value.items.first()
        assertEquals(0L, afterClear.resumeMs)
        assertNull(afterClear.lastPlayedAt)
        assertTrue(repo.state.value.recentlyPlayed.isEmpty())

        // Update user preferences & verify persistence across fresh repository instance
        repo.updatePreferences {
            it.copy(
                defaultSort = MediaSort.SIZE,
                defaultLayout = FileLayoutMode.GRID,
                defaultSpeed = 1.5f,
                autoResume = false,
                autoPlayNext = false,
                backgroundAudioEnabled = false,
                thumbnailsEnabled = false,
                skipDuplicatesOnImport = false,
                autoSyncLinkedFolders = true,
                confirmBeforeDelete = false,
                subtitleSize = SubtitleSize.LARGE,
                subtitlePosition = SubtitlePosition.TOP,
                subtitleStyle = SubtitleStyle.HIGH_CONTRAST
            )
        }

        val reloaded = LibraryRepository(context)
        reloaded.initialize()
        val p = reloaded.state.value.preferences
        assertEquals(MediaSort.SIZE, p.defaultSort)
        assertEquals(FileLayoutMode.GRID, p.defaultLayout)
        assertEquals(1.5f, p.defaultSpeed, 0.001f)
        assertFalse(p.autoResume)
        assertFalse(p.autoPlayNext)
        assertFalse(p.backgroundAudioEnabled)
        assertFalse(p.thumbnailsEnabled)
        assertFalse(p.skipDuplicatesOnImport)
        assertTrue(p.autoSyncLinkedFolders)
        assertFalse(p.confirmBeforeDelete)
        assertEquals(SubtitleSize.LARGE, p.subtitleSize)
        assertEquals(SubtitlePosition.TOP, p.subtitlePosition)
        assertEquals(SubtitleStyle.HIGH_CONTRAST, p.subtitleStyle)

        // Create stale temp and thumbnail files and verify clearCache removes them
        val thumbDir = File(context.cacheDir, "thumbnails").apply { mkdirs() }
        File(thumbDir, "fake_thumb.jpg").writeBytes(ByteArray(1024) { 1 })
        File(context.filesDir, "stale.tmp").writeBytes(ByteArray(512) { 2 })
        reloaded.refreshCacheStats()
        assertTrue(reloaded.state.value.cacheBytes >= 1536L)

        val reclaimed = reloaded.clearCache()
        assertTrue(reclaimed >= 1536L)
        assertEquals(0L, reloaded.state.value.cacheBytes)
    }

    @Test
    fun mediaPlaybackBookmarksPersistAndCanBeToggled() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repo = LibraryRepository(context)
        repo.initialize()

        val mediaFile = File(context.cacheDir, "bookmark_test.mp4")
        mediaFile.writeBytes(ByteArray(2048) { (it % 127).toByte() })
        assertEquals(1, repo.importUris(listOf(Uri.fromFile(mediaFile)), ROOT_FOLDER_ID).importedCount)
        val item = repo.state.value.items.single()

        assertEquals(listOf(30_000L), repo.togglePlaybackBookmark(item.id, 30_000L))
        assertEquals(listOf(30_000L, 60_000L), repo.togglePlaybackBookmark(item.id, 60_000L))
        // A tap within 1.5 seconds toggles the existing bookmark rather than creating a duplicate.
        assertEquals(listOf(60_000L), repo.togglePlaybackBookmark(item.id, 30_700L))

        val reloaded = LibraryRepository(context)
        reloaded.initialize()
        assertEquals(listOf(60_000L), reloaded.state.value.items.single().playbackBookmarksMs)
    }

    @Test
    fun securityPathTraversalAndInvalidRenameAreRejected() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val storage = MediaStorage(context)

        var threwOnTraversal = false
        try {
            storage.fileFor("../escape.mp4")
        } catch (_: IllegalArgumentException) {
            threwOnTraversal = true
        }
        assertTrue(threwOnTraversal)

        val repo = LibraryRepository(context)
        repo.initialize()
        val f = File(context.cacheDir, "safe.mp3").apply { writeBytes(ByteArray(512)) }
        repo.importUris(listOf(Uri.fromFile(f)), ROOT_FOLDER_ID)
        val itemId = repo.state.value.items.first().id

        var threwOnBadName = false
        try {
            repo.renameItem(itemId, "bad/name")
        } catch (_: IllegalArgumentException) {
            threwOnBadName = true
        }
        assertTrue(threwOnBadName)
    }

    @Test
    fun largeLibraryBatchImportPerformanceIsBounded() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val repo = LibraryRepository(context)
        repo.initialize()

        val uris = (1..120).map { idx ->
            val file = File(context.cacheDir, "perf_track_$idx.mp3")
            file.writeBytes(ByteArray(256) { (idx + it).toByte() })
            Uri.fromFile(file)
        }

        val startMs = System.currentTimeMillis()
        val summary = repo.importUris(uris, ROOT_FOLDER_ID, skipDuplicates = true)
        val elapsedMs = System.currentTimeMillis() - startMs

        assertEquals(120, summary.importedCount)
        assertEquals(120, repo.state.value.items.size)
        assertTrue("Batch import of 120 items took too long: ${elapsedMs}ms", elapsedMs < 15_000L)
    }

    @Test
    fun atomicFileOpsRecoversBackupAndPreservesTargetIntegrity() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val target = File(context.cacheDir, "atomic_test_${System.nanoTime()}.json")
        val bak = File(target.parentFile, "${target.name}.bak")
        val missingTemp = File(target.parentFile, "${target.name}.missing.tmp")
        try {
            AtomicFileOps.writeTextAtomically(target, "first_payload")
            assertEquals("first_payload", AtomicFileOps.readTextWithBackupFallback(target))

            // Second write leaves primary with new payload and cleans up .bak
            AtomicFileOps.writeTextAtomically(target, "second_payload")
            assertEquals("second_payload", AtomicFileOps.readTextWithBackupFallback(target))
            assertFalse(bak.exists())

            // Failed replacement with missing temp must leave existing target untouched
            var threwOnMissingTemp = false
            try {
                AtomicFileOps.replaceTargetWithTemp(missingTemp, target)
            } catch (_: IllegalStateException) {
                threwOnMissingTemp = true
            }
            assertTrue(threwOnMissingTemp)
            assertEquals("second_payload", target.readText())

            // Interrupted swap (primary missing/empty while .bak holds previous commit) recovers cleanly
            assertTrue(target.delete())
            bak.writeText("recovered_backup_payload")
            assertEquals("recovered_backup_payload", AtomicFileOps.readTextWithBackupFallback(target))
        } finally {
            target.delete()
            bak.delete()
            missingTemp.delete()
        }
    }

    @Test
    fun archiveManagerRejectsSuspiciousCompressionRatioZipBomb() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val archiveManager = ArchiveManager(context)

        val zipBombFile = File(context.cacheDir, "bomb_test_${System.nanoTime()}.zip")
        val extractDir = File(context.cacheDir, "bomb_extract_${System.nanoTime()}").apply { mkdirs() }
        try {
            ZipOutputStream(zipBombFile.outputStream().buffered()).use { zos ->
                zos.putNextEntry(ZipEntry("huge_zeros.bin"))
                val zeros = ByteArray(64 * 1024)
                // 18 MB of zeros compresses to ~20 KB (> 900:1 ratio)
                repeat(288) {
                    zos.write(zeros)
                }
                zos.closeEntry()
            }

            var rejected = false
            try {
                archiveManager.extractZipToDirectory(
                    uri = Uri.fromFile(zipBombFile),
                    destDir = extractDir,
                    conflictStrategy = ArchiveConflictStrategy.RENAME
                )
            } catch (e: SecurityException) {
                rejected = e.message?.contains("ratio", ignoreCase = true) == true
            }
            assertTrue("Expected ArchiveManager to reject suspicious compression ratio", rejected)
            assertFalse(File(extractDir, "huge_zeros.bin").exists())
        } finally {
            zipBombFile.delete()
            extractDir.deleteRecursively()
        }
    }
}
