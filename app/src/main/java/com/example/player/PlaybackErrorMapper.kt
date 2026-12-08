package com.example.player

import androidx.media3.common.PlaybackException

object PlaybackErrorMapper {

    fun messageFor(error: PlaybackException): String {
        return messageFor(
            errorCode = error.errorCode,
            localizedMessage = error.localizedMessage,
            errorCodeName = error.errorCodeName
        )
    }

    fun messageFor(
        errorCode: Int,
        localizedMessage: String? = null,
        errorCodeName: String = ""
    ): String {
        return when (errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                "This device's hardware or software decoder cannot decode this media codec or resolution."

            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                "This media container format is unsupported or the file header is damaged."

            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "The file could not be found. If it was linked from an external folder, it may have been moved or deleted."

            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ->
                "Read access to this file was denied or expired. Re-link the folder in Settings to restore access."

            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
                "The audio output track could not be initialized on this device."

            else -> {
                val detail = localizedMessage?.takeIf { it.isNotBlank() } ?: errorCodeName
                if (detail.isNotBlank()) {
                    "This file could not be played on this device.\n$detail"
                } else {
                    "This file could not be played on this device."
                }
            }
        }
    }
}
