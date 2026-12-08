import type { MediaItem } from '../models/media_item';

export function resumePositionForAudio(
  item: MediaItem,
  durationMs?: number | null,
): number | null {
  if (item.resumeMs <= 0) return null;
  const knownDuration =
    durationMs && durationMs > 0
      ? durationMs
      : item.durationMs > 0
        ? item.durationMs
        : null;
  if (
    knownDuration !== null &&
    knownDuration > 0 &&
    item.resumeMs >= knownDuration - 3000
  ) {
    return null;
  }
  return item.resumeMs;
}
