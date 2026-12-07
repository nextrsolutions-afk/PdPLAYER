import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/services/playback_gestures.dart';

void main() {
  group('playback seek gestures', () {
    const duration = Duration(minutes: 3);

    test('horizontal drag maps a full screen to a 30-second seek', () {
      expect(
        seekTargetForDrag(
          position: const Duration(seconds: 40),
          duration: duration,
          dragDeltaX: 400,
          screenWidth: 400,
        ),
        const Duration(seconds: 70),
      );
      expect(
        seekTargetForDrag(
          position: const Duration(seconds: 40),
          duration: duration,
          dragDeltaX: -200,
          screenWidth: 400,
        ),
        const Duration(seconds: 25),
      );
    });

    test('drag and double-tap seeks clamp to the media duration', () {
      expect(
        seekTargetForDrag(
          position: const Duration(seconds: 175),
          duration: duration,
          dragDeltaX: 400,
          screenWidth: 400,
        ),
        duration,
      );
      expect(
        seekTargetForTap(
          position: const Duration(seconds: 3),
          duration: duration,
          offsetSeconds: -10,
        ),
        Duration.zero,
      );
      expect(
        seekTargetForTap(
          position: const Duration(seconds: 175),
          duration: duration,
          offsetSeconds: 10,
        ),
        duration,
      );
    });

    test('invalid screen width and empty media stay at a safe position', () {
      expect(
        seekTargetForDrag(
          position: const Duration(seconds: 5),
          duration: duration,
          dragDeltaX: 200,
          screenWidth: 0,
        ),
        const Duration(seconds: 5),
      );
      expect(
        seekTargetForTap(
          position: const Duration(seconds: 5),
          duration: Duration.zero,
          offsetSeconds: 10,
        ),
        Duration.zero,
      );
    });
  });
}
