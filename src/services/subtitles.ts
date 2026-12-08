export interface SubtitleCue {
  startMs: number;
  endMs: number;
  text: string;
}

function parseTimestamp(raw: string): number | null {
  const token = raw.trim().split(/\s+/)[0]?.replace(',', '.');
  if (!token) return null;
  const components = token.split(':');
  if (components.length < 2 || components.length > 3) return null;
  const secondsParts = components[components.length - 1].split('.');
  if (secondsParts.length !== 2 || secondsParts[1].length !== 3) return null;
  const seconds = Number.parseInt(secondsParts[0], 10);
  const milliseconds = Number.parseInt(secondsParts[1], 10);
  const minutes = Number.parseInt(components[components.length - 2], 10);
  const hours = components.length === 3 ? Number.parseInt(components[0], 10) : 0;
  if (
    Number.isNaN(hours) ||
    Number.isNaN(minutes) ||
    Number.isNaN(seconds) ||
    Number.isNaN(milliseconds)
  ) {
    return null;
  }
  if (
    hours < 0 ||
    minutes < 0 ||
    seconds < 0 ||
    milliseconds < 0 ||
    minutes > 59 ||
    seconds > 59
  ) {
    return null;
  }
  return ((hours * 60 + minutes) * 60 + seconds) * 1000 + milliseconds;
}

export function parseSubtitleCues(source: string): SubtitleCue[] {
  const normalized = source
    .replace(/^\uFEFF/, '')
    .replace(/\r\n/g, '\n')
    .replace(/\r/g, '\n');
  const cues: SubtitleCue[] = [];
  for (const block of normalized.split(/\n\s*\n/)) {
    const lines = block.split('\n').map((line) => line.trim());
    const timingIndex = lines.findIndex((line) => line.includes('-->'));
    if (timingIndex < 0) continue;
    const timingParts = lines[timingIndex].split('-->');
    if (timingParts.length !== 2) continue;
    const startMs = parseTimestamp(timingParts[0]);
    const endMs = parseTimestamp(timingParts[1]);
    if (startMs === null || endMs === null || endMs <= startMs) continue;
    const text = lines
      .slice(timingIndex + 1)
      .filter((line) => line.length > 0)
      .join('\n')
      .replace(/<[^>]*>/g, '')
      .trim();
    if (!text) continue;
    cues.push({ startMs, endMs, text });
  }
  cues.sort((a, b) => a.startMs - b.startMs);
  return cues;
}

export function subtitleCueAt(
  cues: SubtitleCue[],
  positionMs: number,
): SubtitleCue | null {
  for (const cue of cues) {
    if (positionMs < cue.startMs) return null;
    if (positionMs < cue.endMs) return cue;
  }
  return null;
}
