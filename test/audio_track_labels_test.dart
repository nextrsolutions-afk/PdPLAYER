import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/services/audio_track_labels.dart';
import 'package:video_player/video_player.dart';

void main() {
  test('uses the track label when available', () {
    const track = VideoAudioTrack(
      id: '0_0',
      label: 'Director commentary',
      language: 'en',
      isSelected: false,
    );

    expect(audioTrackTitle(track, 0), 'Director commentary');
  });

  test('falls back to language for an unlabeled track', () {
    const track = VideoAudioTrack(id: '0_1', language: 'fr', isSelected: false);

    expect(audioTrackTitle(track, 1), 'fr');
  });

  test('uses a numbered title when track metadata is unknown', () {
    const track = VideoAudioTrack(id: '0_2', language: 'und', isSelected: true);

    expect(audioTrackTitle(track, 2), 'Audio track 3');
  });

  test('formats language, codec, and channel details', () {
    const track = VideoAudioTrack(
      id: '0_0',
      language: 'en',
      codec: 'aac',
      channelCount: 6,
      isSelected: true,
    );

    expect(audioTrackDescription(track), 'en · AAC · 6 channels');
  });
}
