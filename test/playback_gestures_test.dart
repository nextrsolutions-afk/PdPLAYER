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

  group('vertical level gestures', () {
    test('drag up raises and drag down lowers the level', () {
      expect(
        levelForVerticalDrag(
          startLevel: 0.5,
          dragDeltaY: -100,
          screenHeight: 400,
        ),
        0.75,
      );
      expect(
        levelForVerticalDrag(
          startLevel: 0.8,
          dragDeltaY: 100,
          screenHeight: 400,
        ),
        0.55,
      );
    });

    test('vertical level gestures clamp and handle invalid screen heights', () {
      expect(
        levelForVerticalDrag(
          startLevel: 0.9,
          dragDeltaY: -300,
          screenHeight: 400,
        ),
        1.0,
      );
      expect(
        levelForVerticalDrag(
          startLevel: 0.2,
          dragDeltaY: 200,
          screenHeight: 400,
        ),
        0.0,
      );
      expect(
        levelForVerticalDrag(startLevel: 0.4, dragDeltaY: 200, screenHeight: 0),
        0.4,
      );
    });
  });
}
