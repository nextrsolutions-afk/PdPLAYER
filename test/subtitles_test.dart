import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/services/subtitles.dart';

void main() {
  test('parses SRT cues and finds the cue at a playback position', () {
    final cues = parseSubtitleCues('''
1
00:00:01,000 --> 00:00:02,500
Hello <i>world</i>

2
00:00:03,000 --> 00:00:04,000
Next line
''');

    expect(cues, hasLength(2));
    expect(cues.first.text, 'Hello world');
    expect(subtitleCueAt(cues, const Duration(milliseconds: 999)), isNull);
    expect(
      subtitleCueAt(cues, const Duration(seconds: 2))?.text,
      'Hello world',
    );
    expect(subtitleCueAt(cues, const Duration(seconds: 3))?.text, 'Next line');
    expect(subtitleCueAt(cues, const Duration(seconds: 4)), isNull);
  });

  test(
    'parses WebVTT timestamps with cue identifiers and skips malformed cues',
    () {
      final cues = parseSubtitleCues('''
WEBVTT

opening
00:00:01.250 --> 00:00:02.000 align:start
Opening caption

bad
00:99:99.000 --> 00:99:99.500
Invalid
''');

      expect(cues, hasLength(1));
      expect(cues.single.startMs, 1250);
      expect(cues.single.endMs, 2000);
    },
  );
}
