function clampPosition(positionMs: number, durationMs: number): number {
  if (durationMs <= 0 || positionMs <= 0) return 0;
  return positionMs > durationMs ? durationMs : positionMs;
}

export function seekTargetForDrag(params: {
  positionMs: number;
  durationMs: number;
  dragDeltaX: number;
  screenWidth: number;
}): number {
  const { positionMs, durationMs, dragDeltaX, screenWidth } = params;
  const safePosition = clampPosition(positionMs, durationMs);
  if (durationMs <= 0 || screenWidth <= 0) return safePosition;

  // A full-width drag moves at most 30 seconds to keep long videos controllable.
  const deltaMs = Math.round((30_000 * dragDeltaX) / screenWidth);
  return clampPosition(safePosition + deltaMs, durationMs);
}

export function seekTargetForTap(params: {
  positionMs: number;
  durationMs: number;
  offsetSeconds: number;
}): number {
  const { positionMs, durationMs, offsetSeconds } = params;
  return clampPosition(
    clampPosition(positionMs, durationMs) + offsetSeconds * 1000,
    durationMs,
  );
}

export function levelForVerticalDrag(params: {
  startLevel: number;
  dragDeltaY: number;
  screenHeight: number;
}): number {
  const { startLevel, dragDeltaY, screenHeight } = params;
  const safeLevel = Number.isFinite(startLevel)
    ? Math.min(1, Math.max(0, startLevel))
    : 0;
  if (
    !Number.isFinite(dragDeltaY) ||
    !Number.isFinite(screenHeight) ||
    screenHeight <= 0
  ) {
    return safeLevel;
  }
  return Math.min(1, Math.max(0, safeLevel - dragDeltaY / screenHeight));
}
