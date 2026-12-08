import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/services/player_picture_in_picture.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('pd_player/pip');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  tearDown(() {
    messenger.setMockMethodCallHandler(channel, null);
  });

  test('requests PiP with the video aspect ratio', () async {
    MethodCall? receivedCall;
    messenger.setMockMethodCallHandler(channel, (call) async {
      receivedCall = call;
      return true;
    });

    expect(await PlayerPictureInPicture.enter(1.5), isTrue);
    expect(receivedCall?.method, 'enterPictureInPicture');
    expect(receivedCall?.arguments, {'aspectRatio': 1.5});
  });

  test('returns false when the platform declines PiP', () async {
    messenger.setMockMethodCallHandler(channel, (_) async => false);

    expect(await PlayerPictureInPicture.enter(16 / 9), isFalse);
  });

  test('returns false when the platform channel is unavailable', () async {
    expect(await PlayerPictureInPicture.enter(16 / 9), isFalse);
  });
}
