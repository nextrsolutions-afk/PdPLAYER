Duration seekTargetForDrag({
  required Duration position,
  required Duration duration,
  required double dragDeltaX,
  required double screenWidth,
}) {
  final safePosition = _clampPosition(position, duration);
  if (duration <= Duration.zero || screenWidth <= 0) return safePosition;

  // A full-width drag moves at most 30 seconds to keep long videos controllable.
  final deltaUs =
      (const Duration(seconds: 30).inMicroseconds * dragDeltaX / screenWidth)
          .round();
  return _clampPosition(
    safePosition + Duration(microseconds: deltaUs),
    duration,
  );
}

Duration seekTargetForTap({
  required Duration position,
  required Duration duration,
  required int offsetSeconds,
}) => _clampPosition(
  _clampPosition(position, duration) + Duration(seconds: offsetSeconds),
  duration,
);

double levelForVerticalDrag({
  required double startLevel,
  required double dragDeltaY,
  required double screenHeight,
}) {
  final safeLevel = startLevel.isFinite
      ? startLevel.clamp(0.0, 1.0).toDouble()
      : 0.0;
  if (!dragDeltaY.isFinite || !screenHeight.isFinite || screenHeight <= 0) {
    return safeLevel;
  }
  return (safeLevel - dragDeltaY / screenHeight).clamp(0.0, 1.0).toDouble();
}

Duration _clampPosition(Duration position, Duration duration) {
  if (duration <= Duration.zero || position <= Duration.zero) {
    return Duration.zero;
  }
  return position > duration ? duration : position;
}
