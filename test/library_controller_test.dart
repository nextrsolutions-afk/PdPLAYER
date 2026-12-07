import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/models/media_item.dart';
import 'package:pd_player/services/external_media_picker.dart';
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

    test(
      'supports nested folders and duplicate names in different parents',
      () async {
        await library.createFolder('Music');
        await library.createFolder('Videos');
        final music = library.folders.singleWhere(
          (folder) => folder.name == 'Music',
        );
        final videos = library.folders.singleWhere(
          (folder) => folder.name == 'Videos',
        );

        await library.createFolder('Live', parentId: music.id);
        await library.createFolder('Live', parentId: videos.id);
        final musicLive = library.childFolders(music.id).single;

        expect(library.folderPath(musicLive.id).map((folder) => folder.name), [
          'Library',
          'Music',
          'Live',
        ]);
        await expectLater(
          library.createFolder('Live', parentId: music.id),
          throwsFormatException,
        );
      },
    );

    test(
      'deleting a parent preserves children and moves its own items up',
      () async {
        await library.createFolder('2026');
        await library.createFolder('Concerts');
        final parent = library.folders.singleWhere(
          (folder) => folder.name == 'Concerts',
        );
        await library.createFolder('2026', parentId: parent.id);
        final child = library.folders.singleWhere(
          (folder) => folder.name == '2026' && folder.parentId == parent.id,
        );
        await library.moveItems([source.id], parent.id);

        await library.deleteFolder(parent.id);

        expect(library.items.single.folderId, rootFolderId);
        expect(
          library.folders.any((folder) => folder.id == parent.id),
          isFalse,
        );
        expect(
          library.folders
              .singleWhere((folder) => folder.id == child.id)
              .parentId,
          rootFolderId,
        );
        expect(
          library.folders.singleWhere((folder) => folder.id == child.id).name,
          '2026 (2)',
        );
        expect(library.folderPath(child.id).map((folder) => folder.name), [
          'Library',
          '2026 (2)',
        ]);
      },
    );

    test(
      'treats folders without a parent in old indexes as root children',
      () async {
        final oldFolder = LibraryFolder.fromJson({
          'id': 'legacy',
          'name': 'Old',
        });
        final migrated = LibraryController.forTesting(
          dataDirectory: tempDirectory,
          preferences: await SharedPreferences.getInstance(),
          folders: [oldFolder],
        );
        addTearDown(migrated.dispose);

        expect(
          migrated.folders
              .singleWhere((folder) => folder.id == 'legacy')
              .parentId,
          rootFolderId,
        );
        expect(migrated.childFolders(rootFolderId).single.name, 'Old');
      },
    );

    test('copies staged folder media into the private library', () async {
      final staging = Directory(
        '${tempDirectory.path}/pd_player_folder_import_test',
      );
      await staging.create();
      final stagedVideo = File('${staging.path}/video.mp4');
      await stagedVideo.writeAsBytes([5, 6, 7, 8]);

      final issues = await library.importStagedFiles([
        StagedMediaFile(name: 'video.mp4', path: stagedVideo.path),
      ]);

      expect(issues, isEmpty);
      expect(library.items, hasLength(2));
      final imported = library.items.singleWhere(
        (item) => item.name == 'video.mp4',
      );
      expect(imported.kind, MediaKind.video);
      expect(imported.sizeBytes, 4);
      expect(await File(library.pathFor(imported)).readAsBytes(), [5, 6, 7, 8]);
    });
  });
}
