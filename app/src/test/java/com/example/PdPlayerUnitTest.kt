package com.example

import com.example.data.PlaybackGestures
import com.example.data.SubtitleParser
import com.example.model.FileCategory
import com.example.model.MediaKind
import com.example.model.fileCategoryForName
import com.example.model.formatBytes
import com.example.model.formatDuration
import com.example.model.mediaKindForName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdPlayerUnitTest {

    @Test
    fun mediaKindForNameDetectsSupportedAudioAndVideo() {
        assertEquals(MediaKind.VIDEO, mediaKindForName("movie.MP4"))
        assertEquals(MediaKind.VIDEO, mediaKindForName("clip.mkv"))
        assertEquals(MediaKind.AUDIO, mediaKindForName("song.flac"))
        assertEquals(MediaKind.AUDIO, mediaKindForName("voice.opus"))
        assertNull(mediaKindForName("document.pdf"))
        assertNull(mediaKindForName("noextension"))
    }

    @Test
    fun fileCategoryForNameClassifiesAllSevenCategories() {
        assertEquals(FileCategory.IMAGES, fileCategoryForName("photo.JPEG"))
        assertEquals(FileCategory.AUDIO, fileCategoryForName("track.mp3"))
        assertEquals(FileCategory.VIDEOS, fileCategoryForName("movie.mkv"))
        assertEquals(FileCategory.DOCUMENTS, fileCategoryForName("report.pdf"))
        assertEquals(FileCategory.DOCUMENTS, fileCategoryForName("subs.srt"))
        assertEquals(FileCategory.INSTALLATION, fileCategoryForName("installer.apk"))
        assertEquals(FileCategory.COMPRESSED, fileCategoryForName("archive.7z"))
        assertEquals(FileCategory.OTHER, fileCategoryForName("binary.dat"))
        assertEquals(FileCategory.OTHER, fileCategoryForName("no_ext"))
    }

    @Test
    fun formatHelpersMatchExpectedOutput() {
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("01:05", formatDuration(65_000L))
        assertEquals("1:01:01", formatDuration(3_661_000L))
    }

    @Test
    fun subtitleParserParsesSrtAndVttAndStripsHtml() {
        val srt = """
            1
            00:00:01,000 --> 00:00:03,500
            <i>Hello</i> world!

            2
            00:00:05.000 --> 00:00:07.250
            Second line
        """.trimIndent()

        val cues = SubtitleParser.parseSubtitleCues(srt)
        assertEquals(2, cues.size)
        assertEquals("Hello world!", cues[0].text)
        assertEquals(1000L, cues[0].startMs)
        assertEquals(3500L, cues[0].endMs)
        assertEquals("Hello world!", SubtitleParser.subtitleCueAt(cues, 2000L)?.text)
        assertNull(SubtitleParser.subtitleCueAt(cues, 4000L))
        assertEquals("Second line", SubtitleParser.subtitleCueAt(cues, 5500L)?.text)
    }

    @Test
    fun playbackGesturesClampAndCalculateTargets() {
        assertEquals(15_000L, PlaybackGestures.seekTargetForDrag(10_000L, 120_000L, 180f, 1080f))
        assertEquals(0L, PlaybackGestures.seekTargetForTap(5_000L, 60_000L, -10))
        assertEquals(60_000L, PlaybackGestures.seekTargetForTap(55_000L, 60_000L, 10))
        assertEquals(0.75f, PlaybackGestures.levelForVerticalDrag(0.5f, -250f, 1000f), 0.001f)
        assertNull(PlaybackGestures.resumePositionForMedia(58_000L, 60_000L))
        assertEquals(30_000L, PlaybackGestures.resumePositionForMedia(30_000L, 60_000L))
    }
}
