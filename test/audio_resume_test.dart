import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/models/media_item.dart';
import 'package:pd_player/services/audio_resume.dart';

void main() {
  MediaItem audio({required int resumeMs, int durationMs = 0}) => MediaItem(
    id: 'track-1',
    name: 'track.mp3',
    storedName: 'track.mp3',
    kind: MediaKind.audio,
    sizeBytes: 1,
    resumeMs: resumeMs,
    durationMs: durationMs,
  );

  test('resumes before the final three seconds', () {
    expect(
      resumePositionForAudio(
        audio(resumeMs: 10_000),
        const Duration(seconds: 30),
      ),
      const Duration(seconds: 10),
    );
  });

  test('starts at zero when resume is absent or near the end', () {
    expect(
      resumePositionForAudio(audio(resumeMs: 0), const Duration(seconds: 30)),
      isNull,
    );
    expect(
      resumePositionForAudio(
        audio(resumeMs: 28_000),
        const Duration(seconds: 30),
      ),
      isNull,
    );
  });
}
