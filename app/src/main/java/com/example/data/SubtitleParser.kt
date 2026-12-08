package com.example.data

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object SubtitleParser {

    const val MAX_SUBTITLE_BYTES = 5 * 1024 * 1024
    private val tagRegex = Regex("<[^>]*>")
    private val blankBlockRegex = Regex("\\n\\s*\\n")
    private val whitespaceRegex = Regex("\\s+")

    fun parseTimestamp(raw: String): Long? {
        val token = raw.trim().split(whitespaceRegex).firstOrNull()?.replace(',', '.') ?: return null
        if (token.isEmpty()) return null
        val components = token.split(':')
        if (components.size !in 2..3) return null
        val secondsParts = components.last().split('.')
        if (secondsParts.size != 2) return null
        val fracRaw = secondsParts[1]
        if (fracRaw.isEmpty() || fracRaw.length > 3 || !fracRaw.all { it.isDigit() }) return null
        val milliseconds = when (fracRaw.length) {
            1 -> fracRaw.toInt() * 100
            2 -> fracRaw.toInt() * 10
            else -> fracRaw.toInt()
        }
        val seconds = secondsParts[0].toIntOrNull() ?: return null
        val minutes = components[components.size - 2].toIntOrNull() ?: return null
        val hours = if (components.size == 3) components[0].toIntOrNull() ?: return null else 0
        if (hours < 0 || minutes !in 0..59 || seconds !in 0..59 || milliseconds !in 0..999) {
            return null
        }
        return ((hours * 60L + minutes) * 60L + seconds) * 1000L + milliseconds
    }

    fun parseSubtitleCues(source: String): List<SubtitleCue> {
        val normalized = source
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
        val cues = mutableListOf<SubtitleCue>()
        for (block in normalized.split(blankBlockRegex)) {
            val lines = block.split('\n').map { it.trim() }
            if (lines.isEmpty()) continue
            val firstUpper = lines.first().uppercase()
            if (firstUpper.startsWith("NOTE") || firstUpper.startsWith("STYLE") || firstUpper.startsWith("REGION")) {
                continue
            }
            val timingIndex = lines.indexOfFirst { it.contains("-->") }
            if (timingIndex < 0) continue
            val timingParts = lines[timingIndex].split("-->")
            if (timingParts.size != 2) continue
            val startMs = parseTimestamp(timingParts[0]) ?: continue
            val endMs = parseTimestamp(timingParts[1]) ?: continue
            if (endMs <= startMs) continue
            val text = lines
                .drop(timingIndex + 1)
                .filter { it.isNotEmpty() }
                .joinToString("\n")
                .replace(tagRegex, "")
                .trim()
            if (text.isEmpty()) continue
            cues.add(SubtitleCue(startMs = startMs, endMs = endMs, text = text))
        }
        cues.sortBy { it.startMs }
        return cues
    }

    fun subtitleCueAt(
        cues: List<SubtitleCue>,
        positionMs: Long,
        syncOffsetMs: Long = 0L
    ): SubtitleCue? {
        val adjustedPos = positionMs - syncOffsetMs
        if (adjustedPos < 0L) return null
        val active = mutableListOf<SubtitleCue>()
        for (cue in cues) {
            if (adjustedPos < cue.startMs) break
            if (adjustedPos < cue.endMs) {
                active.add(cue)
            }
        }
        if (active.isEmpty()) return null
        if (active.size == 1) return active.first()
        return SubtitleCue(
            startMs = active.minOf { it.startMs },
            endMs = active.maxOf { it.endMs },
            text = active.joinToString("\n") { it.text }
        )
    }
}
