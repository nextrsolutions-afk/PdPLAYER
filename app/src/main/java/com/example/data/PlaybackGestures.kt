package com.example.data

import kotlin.math.roundToLong

object PlaybackGestures {

    fun clampPosition(positionMs: Long, durationMs: Long): Long {
        if (durationMs <= 0L || positionMs <= 0L) return 0L
        return if (positionMs > durationMs) durationMs else positionMs
    }

    fun seekTargetForDrag(
        positionMs: Long,
        durationMs: Long,
        dragDeltaX: Float,
        screenWidth: Float
    ): Long {
        val safePosition = clampPosition(positionMs, durationMs)
        if (durationMs <= 0L || screenWidth <= 0f) return safePosition
        // A full-width drag moves at most 30 seconds to keep long videos controllable.
        val deltaMs = ((30_000f * dragDeltaX) / screenWidth).roundToLong()
        return clampPosition(safePosition + deltaMs, durationMs)
    }

    fun seekTargetForTap(
        positionMs: Long,
        durationMs: Long,
        offsetSeconds: Int
    ): Long {
        return clampPosition(
            clampPosition(positionMs, durationMs) + offsetSeconds * 1000L,
            durationMs
        )
    }

    fun levelForVerticalDrag(
        startLevel: Float,
        dragDeltaY: Float,
        screenHeight: Float
    ): Float {
        val safeLevel = if (startLevel.isFinite()) startLevel.coerceIn(0f, 1f) else 0f
        if (!dragDeltaY.isFinite() || !screenHeight.isFinite() || screenHeight <= 0f) {
            return safeLevel
        }
        return (safeLevel - dragDeltaY / screenHeight).coerceIn(0f, 1f)
    }

    fun resumePositionForMedia(resumeMs: Long, durationMs: Long): Long? {
        if (resumeMs <= 0L) return null
        if (durationMs > 0L && resumeMs >= durationMs - 3000L) return null
        return resumeMs
    }
}
