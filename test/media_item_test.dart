import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/models/media_item.dart';

void main() {
  group('mediaKindForName', () {
    test(
      'recognizes common audio and video extensions without case sensitivity',
      () {
        expect(mediaKindForName('movie.MKV'), MediaKind.video);
        expect(mediaKindForName('song.flac'), MediaKind.audio);
      },
    );

    test('returns null for names without a supported extension', () {
      expect(mediaKindForName('no-extension'), isNull);
      expect(mediaKindForName('notes.txt'), isNull);
    });
  });

  test('MediaItem survives a JSON round trip', () {
    final original = MediaItem(
      id: 'media-1',
      name: 'concert.mp4',
      storedName: 'internal-1.mp4',
      kind: MediaKind.video,
      sizeBytes: 1024,
      durationMs: 90000,
      folderId: 'library-root',
      favorite: true,
      lastPlayedAt: DateTime.utc(2026, 12, 6, 12),
      resumeMs: 3500,
      addedAt: DateTime.utc(2026, 12, 1),
    );

    final restored = MediaItem.fromJson(original.toJson());

    expect(restored.id, original.id);
    expect(restored.name, original.name);
    expect(restored.kind, original.kind);
    expect(restored.favorite, isTrue);
    expect(restored.resumeMs, 3500);
    expect(restored.durationMs, 90000);
    expect(restored.lastPlayedAt, original.lastPlayedAt);
  });

  test('formats file sizes for the library list', () {
    expect(formatBytes(20), '20 B');
    expect(formatBytes(1024), '1.0 KB');
    expect(formatBytes(1024 * 1024), '1.0 MB');
  });
}
