package com.example

import androidx.media3.common.PlaybackException
import com.example.data.PlaybackGestures
import com.example.data.SubtitleParser
import com.example.model.MediaKind
import com.example.model.formatBytes
import com.example.model.formatDuration
import com.example.model.mediaKindForName
import com.example.player.PlaybackErrorMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun formatHelpersMatchExpectedOutput() {
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("01:05", formatDuration(65_000L))
        assertEquals("1:01:01", formatDuration(3_661_000L))
    }

    @Test
    fun subtitleParserParsesSrtVttMalformedBlocksAndSyncOffsets() {
        val vtt = """
            WEBVTT

            NOTE This comment block should be ignored

            STYLE
            ::cue { color: white; }

            00:01.5 --> 00:03.50 align:start position:50%
            <i>Hello</i> world!

            malformed_block_without_arrow
            should be ignored

            00:00:05,000 --> 00:00:04,000
            Invalid reversed timestamp should be ignored

            00:00:05.000 --> 00:00:08.000
            First overlapping line

            00:00:06.000 --> 00:00:07.500
            Second overlapping line
        """.trimIndent()

        val cues = SubtitleParser.parseSubtitleCues(vtt)
        assertEquals(3, cues.size)
        assertEquals("Hello world!", cues[0].text)
        assertEquals(1500L, cues[0].startMs)
        assertEquals(3500L, cues[0].endMs)

        // Normal lookup
        assertEquals("Hello world!", SubtitleParser.subtitleCueAt(cues, 2000L)?.text)
        assertNull(SubtitleParser.subtitleCueAt(cues, 4000L))

        // Overlapping cues combined
        val overlap = SubtitleParser.subtitleCueAt(cues, 6500L)?.text
        assertEquals("First overlapping line\nSecond overlapping line", overlap)

        // Sync offset +1000ms delays cue appearance by 1s
        assertNull(SubtitleParser.subtitleCueAt(cues, 2000L, syncOffsetMs = 1000L))
        assertEquals("Hello world!", SubtitleParser.subtitleCueAt(cues, 2800L, syncOffsetMs = 1000L)?.text)
    }

    @Test
    fun playbackGesturesClampAndCalculateTargets() {
        assertEquals(15_000L, PlaybackGestures.seekTargetForDrag(10_000L, 120_000L, 180f, 1080f))
        assertEquals(0L, PlaybackGestures.seekTargetForTap(5_000L, 60_000L, -10))
        assertEquals(60_000L, PlaybackGestures.seekTargetForTap(55_000L, 60_000L, 10))
        assertEquals(0.75f, PlaybackGestures.levelForVerticalDrag(0.5f, -250f, 1000f), 0.001f)
        assertEquals(0.5f, PlaybackGestures.levelForVerticalDrag(0.5f, Float.NaN, 1000f), 0.001f)
        assertNull(PlaybackGestures.resumePositionForMedia(58_000L, 60_000L))
        assertEquals(30_000L, PlaybackGestures.resumePositionForMedia(30_000L, 60_000L))
    }

    @Test
    fun playbackErrorMapperProducesMeaningfulMessages() {
        val decoderMsg = PlaybackErrorMapper.messageFor(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)
        assertTrue(decoderMsg.contains("decoder", ignoreCase = true))

        val ioMsg = PlaybackErrorMapper.messageFor(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        assertTrue(ioMsg.contains("found", ignoreCase = true))

        val permMsg = PlaybackErrorMapper.messageFor(PlaybackException.ERROR_CODE_IO_NO_PERMISSION)
        assertTrue(permMsg.contains("permission", ignoreCase = true) ||
            permMsg.contains("denied", ignoreCase = true))
    }
}
