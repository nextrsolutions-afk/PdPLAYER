import '../models/media_item.dart';

Duration? resumePositionForAudio(MediaItem item, Duration? duration) {
  if (item.resumeMs <= 0) return null;
  final resumeAt = Duration(milliseconds: item.resumeMs);
  final knownDuration =
      duration ??
      (item.durationMs > 0 ? Duration(milliseconds: item.durationMs) : null);
  if (knownDuration != null &&
      knownDuration > Duration.zero &&
      resumeAt >= knownDuration - const Duration(seconds: 3)) {
    return null;
  }
  return resumeAt;
}
