package com.example

import androidx.media3.common.PlaybackException
import com.example.data.PlaybackGestures
import com.example.data.SubtitleParser
import com.example.model.MediaKind
import com.example.model.MediaSourceClassifier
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
    fun onlyDeviceRecorderFilesAppearInVoiceRecordingsSection() {
        assertTrue(MediaSourceClassifier.isVoiceRecording(
            "recording_001.m4a", "/storage/emulated/0/Recordings/Voice Recorder/recording_001.m4a"
        ))
        assertTrue(MediaSourceClassifier.isVoiceRecording(
            "20261210_083000.m4a", "/storage/emulated/0/Recordings/20261210_083000.m4a"
        ))
        assertTrue(!MediaSourceClassifier.isVoiceRecording(
            "PTT-20261210-WA0001.opus", "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/PTT-20261210-WA0001.opus"
        ))
        assertTrue(!MediaSourceClassifier.isVoiceRecording(
            "voice_message.m4a", "/storage/emulated/0/Messenger/Audio/voice_message.m4a"
        ))
        assertTrue(!MediaSourceClassifier.isVoiceRecording(
            "message.m4a", "/storage/emulated/0/Android/data/com.facebook.orca/files/message.m4a"
        ))
        assertTrue(!MediaSourceClassifier.isVoiceRecording(
            "voice_001.ogg", "/storage/emulated/0/Telegram/Telegram Audio/voice_001.ogg"
        ))
        assertTrue(!MediaSourceClassifier.isVoiceRecording(
            "song.mp3", "/storage/emulated/0/VidMate/Songs/song.mp3"
        ))
        assertTrue(MediaSourceClassifier.isMessagingAppVoiceNote(
            "PTT-20261210-WA0001.opus",
            "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/PTT-20261210-WA0001.opus"
        ))
        assertTrue(MediaSourceClassifier.isMessagingAppVoiceNote(
            "PTT-20261210-WA0001.opus",
            null
        ))
        assertEquals(
            "WhatsApp voice note",
            MediaSourceClassifier.classificationLabel("PTT-20261210-WA0001.opus", null)
        )
        assertTrue(MediaSourceClassifier.isMessagingAppVoiceNote(
            "voice_001.ogg",
            "/storage/emulated/0/Telegram/Telegram Audio/voice_001.ogg"
        ))
        assertTrue(MediaSourceClassifier.isMessagingAppVoiceNote(
            "voice_message.m4a",
            "/storage/emulated/0/Messenger/Audio/voice_message.m4a"
        ))
        assertEquals(
            "WhatsApp voice note",
            MediaSourceClassifier.classificationLabel(
                "PTT-20261210-WA0001.opus",
                "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/PTT-20261210-WA0001.opus"
            )
        )
        assertEquals(
            "Messenger voice message",
            MediaSourceClassifier.classificationLabel(
                "voice_message.m4a",
                "/storage/emulated/0/Messenger/Audio/voice_message.m4a"
            )
        )
        assertEquals(
            "Facebook audio message",
            MediaSourceClassifier.classificationLabel(
                "audio_message.m4a",
                "/storage/emulated/0/Android/data/com.facebook.katana/files/audio_message.m4a"
            )
        )
        assertEquals(
            "Telegram voice message",
            MediaSourceClassifier.classificationLabel(
                "voice_001.ogg",
                "/storage/emulated/0/Telegram/Telegram Audio/voice_001.ogg"
            )
        )
        assertEquals(
            "Device voice recording",
            MediaSourceClassifier.classificationLabel(
                "recording_001.m4a",
                "/storage/emulated/0/Recordings/Voice Recorder/recording_001.m4a"
            )
        )
        assertTrue(!MediaSourceClassifier.isMessagingAppVoiceNote(
            "song.mp3",
            "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/song.mp3"
        ))
        assertTrue(!MediaSourceClassifier.isMessagingAppVoiceNote(
            "recording_001.m4a",
            "/storage/emulated/0/Recordings/Voice Recorder/recording_001.m4a"
        ))
        assertEquals("VidMate Songs", MediaSourceClassifier.sourceFolderLabel(
            "/storage/emulated/0/VidMate/Songs/song.mp3"
        ))
        assertEquals("Downloads", MediaSourceClassifier.sourceFolderLabel(
            "/storage/emulated/0/Download/song.mp3"
        ))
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

    @Test
    fun subtitleParserHandlesLargeUnsortedOverlappingAndBinarySearchCorrectly() {
        val sb = StringBuilder()
        // Include a long-spanning overlapping narrator track at the start
        sb.append("00:00:00.500 --> 00:10:00.000\nNarrator track\n\n")
        for (i in 499 downTo 0) {
            val sec = i + 1
            val h = sec / 3600
            val m = (sec % 3600) / 60
            val s = sec % 60
            sb.append(
                "%02d:%02d:%02d.000 --> %02d:%02d:%02d.700\nCue #%d\n\n".format(
                    h, m, s, h, m, s, i
                )
            )
        }
        val parsed = SubtitleParser.parseSubtitleCues(sb.toString())
        assertEquals(501, parsed.size)
        // Cue #250 starts at 251s = 251_000ms and overlaps Narrator track
        val hit = SubtitleParser.subtitleCueAt(parsed, 251_300L)
        assertEquals("Narrator track\nCue #250", hit?.text)
        // Between Cue #250 and #251 (at 251_850ms) only Narrator track should match
        assertEquals("Narrator track", SubtitleParser.subtitleCueAt(parsed, 251_850L)?.text)

        // Direct unsorted cue list fallback
        val unsorted = listOf(
            com.example.data.SubtitleCue(5000L, 6000L, "Later"),
            com.example.data.SubtitleCue(1000L, 2000L, "Earlier")
        )
        assertEquals("Earlier", SubtitleParser.subtitleCueAt(unsorted, 1500L)?.text)
        assertEquals("Later", SubtitleParser.subtitleCueAt(unsorted, 5500L)?.text)
    }

    @Test
    fun documentHelperDecodeBytesDetectsUtf16AndUtf8Bom() {
        val sample = "Subtítulo 日本語"
        val utf16LeBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        val (decodedLe, nameLe) = com.example.data.DocumentHelper.decodeBytes(utf16LeBytes)
        assertEquals(sample, decodedLe)
        assertEquals("UTF-16 LE", nameLe)

        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.toByteArray(Charsets.UTF_8)
        val (decodedUtf8, nameUtf8) = com.example.data.DocumentHelper.decodeBytes(utf8BomBytes)
        assertEquals(sample, decodedUtf8)
        assertEquals("UTF-8 (BOM)", nameUtf8)
    }
}
