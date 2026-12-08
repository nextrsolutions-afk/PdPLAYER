package com.example.data

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object SubtitleParser {

    private val tagRegex = Regex("<[^>]*>")
    private val blankBlockRegex = Regex("\\n\\s*\\n")
    private val whitespaceRegex = Regex("\\s+")

    fun parseTimestamp(raw: String): Long? {
        val token = raw.trim().split(whitespaceRegex).firstOrNull()?.replace(',', '.') ?: return null
        if (token.isEmpty()) return null
        val components = token.split(':')
        if (components.size !in 2..3) return null
        val secondsParts = components.last().split('.')
        if (secondsParts.size != 2 || secondsParts[1].length != 3) return null
        val seconds = secondsParts[0].toIntOrNull() ?: return null
        val milliseconds = secondsParts[1].toIntOrNull() ?: return null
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

    fun subtitleCueAt(cues: List<SubtitleCue>, positionMs: Long): SubtitleCue? {
        for (cue in cues) {
            if (positionMs < cue.startMs) return null
            if (positionMs < cue.endMs) return cue
        }
        return null
    }
}
