import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/models/media_item.dart';
import 'package:pd_player/services/library_controller.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  group('LibraryController file operations', () {
    late Directory tempDirectory;
    late LibraryController library;
    late MediaItem source;

    setUp(() async {
      SharedPreferences.setMockInitialValues({});
      final preferences = await SharedPreferences.getInstance();
      tempDirectory = await Directory.systemTemp.createTemp('pd_player_test_');
      source = MediaItem(
        id: 'track-1',
        name: 'track.mp3',
        storedName: 'track-1.mp3',
        kind: MediaKind.audio,
        sizeBytes: 4,
        folderId: rootFolderId,
      );
      library = LibraryController.forTesting(
        dataDirectory: tempDirectory,
        preferences: preferences,
        items: [source],
      );
      await File(library.pathFor(source)).create(recursive: true);
      await File(library.pathFor(source)).writeAsBytes([1, 2, 3, 4]);
    });

    tearDown(() async {
      library.dispose();
      await tempDirectory.delete(recursive: true);
    });

    test('renames, duplicates, moves, and deletes imported copies', () async {
      await library.renameItem(source.id, 'renamed');
      expect(library.items.single.name, 'renamed.mp3');

      await library.duplicateItem(source.id);
      expect(library.items, hasLength(2));
      final duplicate = library.items.singleWhere(
        (item) => item.id != source.id,
      );
      expect(await File(library.pathFor(duplicate)).exists(), isTrue);

      await library.createFolder('Roadtrip');
      final folder = library.folders.singleWhere(
        (item) => item.name == 'Roadtrip',
      );
      await library.moveItems([duplicate.id], folder.id);
      expect(
        library.items.singleWhere((item) => item.id == duplicate.id).folderId,
        folder.id,
      );

      await library.deleteItems([source.id]);
      expect(library.items.map((item) => item.id), isNot(contains(source.id)));
      expect(await File(library.pathFor(source)).exists(), isFalse);
    });

    test('deleting a folder returns its items to the library root', () async {
      await library.createFolder('Roadtrip');
      final folder = library.folders.singleWhere(
        (item) => item.name == 'Roadtrip',
      );
      await library.moveItems([source.id], folder.id);
      await library.deleteFolder(folder.id);

      expect(library.items.single.folderId, rootFolderId);
      expect(library.folders.any((item) => item.id == folder.id), isFalse);
    });
  });
}
