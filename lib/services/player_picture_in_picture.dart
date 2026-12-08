import 'package:flutter/services.dart';

class PlayerPictureInPicture {
  const PlayerPictureInPicture._();

  static const MethodChannel _channel = MethodChannel('pd_player/pip');

  static Future<bool> enter(double aspectRatio) async {
    try {
      return await _channel.invokeMethod<bool>('enterPictureInPicture', {
            'aspectRatio': aspectRatio,
          }) ??
          false;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
  }

  static void setModeListener(void Function(bool) listener) {
    _channel.setMethodCallHandler((call) async {
      if (call.method != 'pictureInPictureChanged') return;
      final arguments = call.arguments;
      if (arguments is Map && arguments['isInPictureInPicture'] is bool) {
        listener(arguments['isInPictureInPicture'] as bool);
      }
    });
  }

  static void clearModeListener() => _channel.setMethodCallHandler(null);
}
