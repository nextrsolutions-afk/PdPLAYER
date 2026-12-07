import 'dart:io';

import 'package:flutter/services.dart';

class StagedMediaFile {
  const StagedMediaFile({required this.name, required this.path});

  final String name;
  final String path;

  factory StagedMediaFile.fromPlatformMap(Object? value) {
    if (value is! Map) {
      throw const FormatException('The folder picker returned invalid media.');
    }
    final name = value['name'];
    final path = value['path'];
    if (name is! String || path is! String || name.isEmpty || path.isEmpty) {
      throw const FormatException('The folder picker returned invalid media.');
    }
    return StagedMediaFile(name: name, path: path);
  }
}

class ExternalMediaPicker {
  const ExternalMediaPicker();

  static const MethodChannel _channel = MethodChannel(
    'pd_player/external_media',
  );

  Future<List<StagedMediaFile>?> pickAndStageMedia() async {
    final raw = await _channel.invokeMethod<List<dynamic>>('pickAndStageMedia');
    if (raw == null) return null;
    return List.unmodifiable(raw.map(StagedMediaFile.fromPlatformMap));
  }

  Future<void> cleanup(List<StagedMediaFile> files) async {
    final directories = files
        .map((file) => Directory(file.path).parent.path)
        .toSet();
    for (final path in directories) {
      final directory = Directory(path);
      final name = path.split(Platform.pathSeparator).last;
      if (!name.startsWith('pd_player_folder_import_')) continue;
      if (await directory.exists()) await directory.delete(recursive: true);
    }
  }
}
