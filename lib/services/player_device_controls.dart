import 'package:flutter/services.dart';

class PlayerDeviceControls {
  PlayerDeviceControls._();

  static const MethodChannel _channel = MethodChannel(
    'pd_player/device_controls',
  );

  static Future<double> readBrightness() async {
    final value = await _channel.invokeMethod<num>('getBrightness');
    return (value?.toDouble() ?? 0.5).clamp(0.0, 1.0).toDouble();
  }

  static Future<void> setBrightness(double value) => _channel
      .invokeMethod<void>('setBrightness', {'value': value.clamp(0.0, 1.0)});

  static Future<void> restoreBrightness() =>
      _channel.invokeMethod<void>('resetBrightness');
}
