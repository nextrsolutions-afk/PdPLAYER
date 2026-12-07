class SubtitleCue {
  const SubtitleCue({
    required this.startMs,
    required this.endMs,
    required this.text,
  });

  final int startMs;
  final int endMs;
  final String text;
}

List<SubtitleCue> parseSubtitleCues(String source) {
  final normalized = source
      .replaceFirst('\uFEFF', '')
      .replaceAll('\r\n', '\n')
      .replaceAll('\r', '\n');
  final cues = <SubtitleCue>[];
  for (final block in normalized.split(RegExp(r'\n\s*\n'))) {
    final lines = block.split('\n').map((line) => line.trim()).toList();
    final timingIndex = lines.indexWhere((line) => line.contains('-->'));
    if (timingIndex < 0) continue;
    final timingParts = lines[timingIndex].split('-->');
    if (timingParts.length != 2) continue;
    final startMs = _parseTimestamp(timingParts[0]);
    final endMs = _parseTimestamp(timingParts[1]);
    if (startMs == null || endMs == null || endMs <= startMs) continue;
    final text = lines
        .skip(timingIndex + 1)
        .where((line) => line.isNotEmpty)
        .join('\n')
        .replaceAll(RegExp(r'<[^>]*>'), '')
        .trim();
    if (text.isEmpty) continue;
    cues.add(SubtitleCue(startMs: startMs, endMs: endMs, text: text));
  }
  cues.sort((a, b) => a.startMs.compareTo(b.startMs));
  return List.unmodifiable(cues);
}

SubtitleCue? subtitleCueAt(List<SubtitleCue> cues, Duration position) {
  final milliseconds = position.inMilliseconds;
  for (final cue in cues) {
    if (milliseconds < cue.startMs) return null;
    if (milliseconds < cue.endMs) return cue;
  }
  return null;
}

int? _parseTimestamp(String raw) {
  final token = raw.trim().split(RegExp(r'\s+')).first.replaceAll(',', '.');
  final components = token.split(':');
  if (components.length < 2 || components.length > 3) return null;
  final secondsParts = components.last.split('.');
  if (secondsParts.length != 2 || secondsParts[1].length != 3) return null;
  final seconds = int.tryParse(secondsParts[0]);
  final milliseconds = int.tryParse(secondsParts[1]);
  final minutes = int.tryParse(components[components.length - 2]);
  final hours = components.length == 3 ? int.tryParse(components[0]) : 0;
  if (hours == null ||
      minutes == null ||
      seconds == null ||
      milliseconds == null) {
    return null;
  }
  if (minutes > 59 || seconds > 59) return null;
  return (((hours * 60 + minutes) * 60) + seconds) * 1000 + milliseconds;
}
