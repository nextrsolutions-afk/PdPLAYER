import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:file_picker/file_picker.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path_provider/path_provider.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../models/media_item.dart';
import 'external_media_picker.dart';

const rootFolderId = 'library-root';

class ImportIssue {
  const ImportIssue(this.fileName, this.message);

  final String fileName;
  final String message;
}

class LibraryController extends ChangeNotifier {
  LibraryController._({
    required Directory dataDirectory,
    required SharedPreferences preferences,
    List<MediaItem> items = const [],
    List<LibraryFolder> folders = const [],
  }) : _dataDirectory = dataDirectory,
       _preferences = preferences,
       _items = [...items],
       _folders = [
         const LibraryFolder(id: rootFolderId, name: 'Library'),
         ...folders
             .where((folder) => folder.id != rootFolderId)
             .map(
               (folder) => folder.parentId == null
                   ? folder.copyWith(parentId: rootFolderId)
                   : folder,
             ),
       ] {
    _normalizeFolderParents();
  }

  final Directory _dataDirectory;
  final SharedPreferences _preferences;
  final List<MediaItem> _items;
  final List<LibraryFolder> _folders;
  late final Directory _mediaDirectory = Directory(
    '${_dataDirectory.path}/media',
  );
  late final File _indexFile = File('${_dataDirectory.path}/library.json');
  Future<void> _writeTail = Future<void>.value();
  ThemeMode _themeMode = ThemeMode.dark;

  List<MediaItem> get items => List.unmodifiable(_items);
  List<LibraryFolder> get folders => List.unmodifiable(_folders);
  ThemeMode get themeMode => _themeMode;

  List<LibraryFolder> childFolders(String parentId) {
    final children = _folders
        .where((folder) => folder.parentId == parentId)
        .toList();
    children.sort(
      (a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()),
    );
    return List.unmodifiable(children);
  }

  List<LibraryFolder> folderPath(String id) {
    final byId = {for (final folder in _folders) folder.id: folder};
    var current = byId[id];
    if (current == null) return const [];
    final path = <LibraryFolder>[];
    final visited = <String>{};
    while (current != null && visited.add(current.id)) {
      path.add(current);
      if (current.id == rootFolderId) break;
      current = byId[current.parentId ?? rootFolderId];
    }
    if (path.isEmpty || path.last.id != rootFolderId) {
      return [byId[rootFolderId]!];
    }
    return List.unmodifiable(path.reversed);
  }

  static Future<LibraryController> create() async {
    final support = await getApplicationSupportDirectory();
    final data = Directory('${support.path}/pd_player');
    await data.create(recursive: true);
    final controller = LibraryController._(
      dataDirectory: data,
      preferences: await SharedPreferences.getInstance(),
    );
    await controller._load();
    return controller;
  }

  factory LibraryController.forTesting({
    required Directory dataDirectory,
    required SharedPreferences preferences,
    List<MediaItem> items = const [],
    List<LibraryFolder> folders = const [],
  }) => LibraryController._(
    dataDirectory: dataDirectory,
    preferences: preferences,
    items: items,
    folders: folders,
  );

  String pathFor(MediaItem item) =>
      '${_mediaDirectory.path}/${item.storedName}';

  List<MediaItem> itemsFor({
    MediaKind? kind,
    String? folderId,
    bool favoritesOnly = false,
    bool recentOnly = false,
  }) {
    final filtered = _items.where((item) {
      if (kind != null && item.kind != kind) return false;
      if (folderId != null && item.folderId != folderId) return false;
      if (favoritesOnly && !item.favorite) return false;
      if (recentOnly && item.lastPlayedAt == null) return false;
      return true;
    }).toList();
    if (recentOnly) {
      filtered.sort((a, b) => b.lastPlayedAt!.compareTo(a.lastPlayedAt!));
    } else {
      filtered.sort(
        (a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()),
      );
    }
    return filtered;
  }

  List<MediaItem> get recentlyPlayed => itemsFor(recentOnly: true);

  List<MediaItem> get recentlyAdded {
    final sorted = [..._items]
      ..sort(
        (a, b) =>
            (b.addedAt ?? DateTime(0)).compareTo(a.addedAt ?? DateTime(0)),
      );
    return sorted;
  }

  Future<List<ImportIssue>> importFiles(
    List<PlatformFile> pickedFiles, {
    String folderId = rootFolderId,
  }) async {
    await _mediaDirectory.create(recursive: true);
    final issues = <ImportIssue>[];
    var imported = false;
    for (final picked in pickedFiles) {
      final kind = mediaKindForName(picked.name);
      if (kind == null) {
        issues.add(
          ImportIssue(
            picked.name,
            'This file type is not supported by the library.',
          ),
        );
        continue;
      }

      final extension = picked.name.contains('.')
          ? picked.name.split('.').last.toLowerCase()
          : 'media';
      final id =
          '${DateTime.now().microsecondsSinceEpoch.toRadixString(36)}_${_items.length}';
      final storedName = '$id.$extension';
      final target = File('${_mediaDirectory.path}/$storedName');
      try {
        final sink = target.openWrite();
        try {
          await sink.addStream(picked.readAsByteStream());
        } finally {
          await sink.close();
        }
        final size = await target.length();
        _items.add(
          MediaItem(
            id: id,
            name: picked.name,
            storedName: storedName,
            kind: kind,
            sizeBytes: size,
            folderId: folderId,
            addedAt: DateTime.now(),
          ),
        );
        imported = true;
      } catch (error) {
        if (await target.exists()) await target.delete();
        issues.add(
          ImportIssue(picked.name, 'Could not import this file: $error'),
        );
      }
    }
    if (imported) {
      notifyListeners();
      await _save();
    }
    return issues;
  }

  Future<List<ImportIssue>> importStagedFiles(
    List<StagedMediaFile> stagedFiles, {
    String folderId = rootFolderId,
  }) async {
    await _mediaDirectory.create(recursive: true);
    final issues = <ImportIssue>[];
    var imported = false;
    for (final staged in stagedFiles) {
      final kind = mediaKindForName(staged.name);
      if (kind == null) {
        issues.add(
          ImportIssue(
            staged.name,
            'This file type is not supported by the library.',
          ),
        );
        continue;
      }

      final extension = staged.name.contains('.')
          ? staged.name.split('.').last.toLowerCase()
          : 'media';
      final id =
          '${DateTime.now().microsecondsSinceEpoch.toRadixString(36)}_${_items.length}';
      final storedName = '$id.$extension';
      final target = File('${_mediaDirectory.path}/$storedName');
      try {
        final source = File(staged.path);
        if (!await source.exists()) {
          throw const FileSystemException('The staged file no longer exists.');
        }
        final copied = await source.copy(target.path);
        _items.add(
          MediaItem(
            id: id,
            name: staged.name,
            storedName: storedName,
            kind: kind,
            sizeBytes: await copied.length(),
            folderId: folderId,
            addedAt: DateTime.now(),
          ),
        );
        imported = true;
      } catch (error) {
        if (await target.exists()) await target.delete();
        issues.add(
          ImportIssue(staged.name, 'Could not import this file: $error'),
        );
      }
    }
    if (imported) {
      notifyListeners();
      await _save();
    }
    return issues;
  }

  Future<void> toggleFavorite(String id) async {
    final index = _items.indexWhere((item) => item.id == id);
    if (index < 0) return;
    _items[index] = _items[index].copyWith(favorite: !_items[index].favorite);
    notifyListeners();
    await _save();
  }

  Future<void> recordOpened(String id, {Duration? duration}) async {
    final index = _items.indexWhere((item) => item.id == id);
    if (index < 0) return;
    _items[index] = _items[index].copyWith(
      lastPlayedAt: DateTime.now(),
      durationMs: duration?.inMilliseconds,
    );
    notifyListeners();
    await _save();
  }

  Future<void> saveResumePosition(String id, Duration position) async {
    final index = _items.indexWhere((item) => item.id == id);
    if (index < 0) return;
    _items[index] = _items[index].copyWith(resumeMs: position.inMilliseconds);
    await _save();
  }

  Future<void> renameItem(String id, String newName) async {
    final index = _items.indexWhere((item) => item.id == id);
    if (index < 0) return;
    final trimmed = newName.trim();
    if (trimmed.isEmpty || trimmed.contains('/') || trimmed.contains('\\')) {
      throw const FormatException('Enter a valid file name.');
    }
    final extension = _items[index].name.contains('.')
        ? '.${_items[index].name.split('.').last}'
        : '';
    final name =
        extension.isNotEmpty &&
            !trimmed.toLowerCase().endsWith(extension.toLowerCase())
        ? '$trimmed$extension'
        : trimmed;
    if (_items.any(
      (item) => item.id != id && item.name.toLowerCase() == name.toLowerCase(),
    )) {
      throw const FormatException(
        'A file with that name already exists in the library.',
      );
    }
    _items[index] = _items[index].copyWith(name: name);
    notifyListeners();
    await _save();
  }

  Future<void> renameFolder(String id, String newName) async {
    if (id == rootFolderId)
      throw const FormatException('The Library folder cannot be renamed.');
    final index = _folders.indexWhere((folder) => folder.id == id);
    if (index < 0) return;
    final name = newName.trim();
    if (name.isEmpty || name.contains('/') || name.contains('\\')) {
      throw const FormatException('Enter a valid folder name.');
    }
    if (_folders.any(
      (folder) =>
          folder.id != id &&
          folder.parentId == _folders[index].parentId &&
          folder.name.toLowerCase() == name.toLowerCase(),
    )) {
      throw const FormatException('A folder with that name already exists.');
    }
    _folders[index] = _folders[index].copyWith(name: name);
    notifyListeners();
    await _save();
  }

  Future<void> createFolder(
    String name, {
    String parentId = rootFolderId,
  }) async {
    final trimmed = name.trim();
    if (trimmed.isEmpty || trimmed.contains('/') || trimmed.contains('\\')) {
      throw const FormatException('Enter a valid folder name.');
    }
    if (!_folders.any((folder) => folder.id == parentId)) {
      throw const FormatException('Choose a folder that still exists.');
    }
    if (_folders.any(
      (folder) =>
          folder.parentId == parentId &&
          folder.name.toLowerCase() == trimmed.toLowerCase(),
    )) {
      throw const FormatException('A folder with that name already exists.');
    }
    _folders.add(
      LibraryFolder(
        id: 'folder_${DateTime.now().microsecondsSinceEpoch.toRadixString(36)}',
        name: trimmed,
        parentId: parentId,
      ),
    );
    notifyListeners();
    await _save();
  }

  Future<void> deleteFolder(String id) async {
    if (id == rootFolderId) return;
    final index = _folders.indexWhere((folder) => folder.id == id);
    if (index < 0) return;
    final folder = _folders[index];
    final parentId =
        _folders.any((candidate) => candidate.id == folder.parentId)
        ? folder.parentId!
        : rootFolderId;
    _folders.removeWhere((folder) => folder.id == id);
    for (var i = 0; i < _folders.length; i++) {
      if (_folders[i].parentId == id) {
        final name = _availableFolderName(
          _folders[i].name,
          parentId,
          excludingId: _folders[i].id,
        );
        _folders[i] = _folders[i].copyWith(name: name, parentId: parentId);
      }
    }
    for (var i = 0; i < _items.length; i++) {
      if (_items[i].folderId == id)
        _items[i] = _items[i].copyWith(folderId: parentId);
    }
    notifyListeners();
    await _save();
  }

  Future<void> moveItems(Iterable<String> ids, String folderId) async {
    if (!_folders.any((folder) => folder.id == folderId)) {
      throw const FormatException('Choose a folder that still exists.');
    }
    final selected = ids.toSet();
    for (var i = 0; i < _items.length; i++) {
      if (selected.contains(_items[i].id)) {
        _items[i] = _items[i].copyWith(folderId: folderId);
      }
    }
    notifyListeners();
    await _save();
  }

  Future<void> duplicateItem(String id) async {
    final index = _items.indexWhere((item) => item.id == id);
    if (index < 0) return;
    final source = _items[index];
    final newId =
        '${DateTime.now().microsecondsSinceEpoch.toRadixString(36)}_copy';
    final storedName = '$newId.${source.storedName.split('.').last}';
    final copied = await File(
      pathFor(source),
    ).copy('${_mediaDirectory.path}/$storedName');
    _items.add(
      MediaItem(
        id: newId,
        name: _copyName(source.name),
        storedName: storedName,
        kind: source.kind,
        sizeBytes: await copied.length(),
        durationMs: source.durationMs,
        folderId: source.folderId,
        addedAt: DateTime.now(),
      ),
    );
    notifyListeners();
    await _save();
  }

  Future<void> deleteItems(Iterable<String> ids) async {
    final selected = ids.toSet();
    final removed = _items.where((item) => selected.contains(item.id)).toList();
    for (final item in removed) {
      final file = File(pathFor(item));
      if (await file.exists()) await file.delete();
    }
    _items.removeWhere((item) => selected.contains(item.id));
    notifyListeners();
    await _save();
  }

  Future<void> setThemeMode(ThemeMode mode) async {
    _themeMode = mode;
    notifyListeners();
    await _preferences.setString('themeMode', mode.name);
  }

  String _copyName(String name) {
    final dot = name.lastIndexOf('.');
    if (dot <= 0) return '$name copy';
    return '${name.substring(0, dot)} copy${name.substring(dot)}';
  }

  String _availableFolderName(
    String name,
    String parentId, {
    required String excludingId,
  }) {
    var candidate = name;
    var suffix = 2;
    while (_folders.any(
      (folder) =>
          folder.id != excludingId &&
          folder.parentId == parentId &&
          folder.name.toLowerCase() == candidate.toLowerCase(),
    )) {
      candidate = '$name ($suffix)';
      suffix++;
    }
    return candidate;
  }

  Future<void> _load() async {
    _themeMode = ThemeMode.values.firstWhere(
      (mode) => mode.name == _preferences.getString('themeMode'),
      orElse: () => ThemeMode.dark,
    );
    await _mediaDirectory.create(recursive: true);
    if (await _indexFile.exists()) {
      try {
        final data =
            jsonDecode(await _indexFile.readAsString()) as Map<String, dynamic>;
        _items
          ..clear()
          ..addAll(
            (data['items'] as List<dynamic>? ?? const []).map(
              (entry) =>
                  MediaItem.fromJson(Map<String, Object?>.from(entry as Map)),
            ),
          );
        _folders
          ..clear()
          ..add(const LibraryFolder(id: rootFolderId, name: 'Library'))
          ..addAll(
            (data['folders'] as List<dynamic>? ?? const [])
                .map(
                  (entry) => LibraryFolder.fromJson(
                    Map<String, Object?>.from(entry as Map),
                  ),
                )
                .where((folder) => folder.id != rootFolderId),
          );
        _normalizeFolderParents();
      } on Object {
        // A damaged index should not prevent access to the app; keep a clean library.
        _items.clear();
        _folders
          ..clear()
          ..add(const LibraryFolder(id: rootFolderId, name: 'Library'));
      }
    }
    final missing = <String>[];
    for (final item in _items) {
      if (!await File(pathFor(item)).exists()) missing.add(item.id);
    }
    _items.removeWhere((item) => missing.contains(item.id));
  }

  void _normalizeFolderParents() {
    final seenIds = <String>{rootFolderId};
    _folders.removeWhere(
      (folder) => folder.id == rootFolderId || !seenIds.add(folder.id),
    );
    if (_folders.isEmpty || _folders.first.id != rootFolderId) {
      _folders.insert(
        0,
        const LibraryFolder(id: rootFolderId, name: 'Library'),
      );
    }

    final ids = _folders.map((folder) => folder.id).toSet();
    for (var i = 1; i < _folders.length; i++) {
      final parentId = _folders[i].parentId;
      if (parentId == null ||
          !ids.contains(parentId) ||
          parentId == _folders[i].id) {
        _folders[i] = _folders[i].copyWith(parentId: rootFolderId);
      }
    }

    for (var i = 1; i < _folders.length; i++) {
      final startId = _folders[i].id;
      final visited = <String>{startId};
      var parentId = _folders[i].parentId;
      var cycle = false;
      while (parentId != null && parentId != rootFolderId) {
        if (!visited.add(parentId)) {
          cycle = true;
          break;
        }
        final parent = _folders.where((folder) => folder.id == parentId);
        parentId = parent.isEmpty ? rootFolderId : parent.first.parentId;
      }
      if (cycle) _folders[i] = _folders[i].copyWith(parentId: rootFolderId);
    }

    for (var i = 0; i < _items.length; i++) {
      if (_items[i].folderId == null || !ids.contains(_items[i].folderId)) {
        _items[i] = _items[i].copyWith(folderId: rootFolderId);
      }
    }
  }

  Future<void> _save() {
    final snapshot = jsonEncode({
      'items': _items.map((item) => item.toJson()).toList(),
      'folders': _folders
          .where((folder) => folder.id != rootFolderId)
          .map((folder) => folder.toJson())
          .toList(),
    });
    final write = () async {
      final temporary = File('${_indexFile.path}.tmp');
      await temporary.writeAsString(snapshot, flush: true);
      await temporary.rename(_indexFile.path);
    };
    _writeTail = _writeTail.then((_) => write(), onError: (_) => write());
    return _writeTail;
  }
}
