import 'package:just_audio/just_audio.dart';
import 'package:just_audio_background/just_audio_background.dart' as background;

class BackgroundAudioPlayback {
  BackgroundAudioPlayback._();

  static BackgroundAudioPlayback? _instance;
  static bool get hasInstance => _instance != null;
  static BackgroundAudioPlayback get instance =>
      _instance ??= BackgroundAudioPlayback._();

  final AudioPlayer player = AudioPlayer();

  static Future<void> initialize() => background.JustAudioBackground.init(
    androidNotificationChannelId: 'dev.pdplayer.audio',
    androidNotificationChannelName: 'PD PLAYER audio',
    androidNotificationChannelDescription: 'Background audio playback',
    androidNotificationOngoing: true,
    androidStopForegroundOnPause: false,
  );
}
