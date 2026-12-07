enum MediaKind { video, audio }

const videoExtensions = <String>{
  'avi',
  'm4v',
  'mkv',
  'mov',
  'mp4',
  'mpeg',
  'mpg',
  'ts',
  'webm',
  '3gp',
};

const audioExtensions = <String>{
  'aac',
  'aiff',
  'flac',
  'm4a',
  'mp3',
  'oga',
  'ogg',
  'opus',
  'wav',
  'wma',
};

const mediaExtensions = <String>{...videoExtensions, ...audioExtensions};

MediaKind? mediaKindForName(String name) {
  final dot = name.lastIndexOf('.');
  if (dot < 0 || dot == name.length - 1) return null;
  final extension = name.substring(dot + 1).toLowerCase();
  if (videoExtensions.contains(extension)) return MediaKind.video;
  if (audioExtensions.contains(extension)) return MediaKind.audio;
  return null;
}

class MediaItem {
  const MediaItem({
    required this.id,
    required this.name,
    required this.storedName,
    required this.kind,
    required this.sizeBytes,
    this.durationMs = 0,
    this.folderId,
    this.favorite = false,
    this.lastPlayedAt,
    this.resumeMs = 0,
    this.addedAt,
  });

  final String id;
  final String name;
  final String storedName;
  final MediaKind kind;
  final int sizeBytes;
  final int durationMs;
  final String? folderId;
  final bool favorite;
  final DateTime? lastPlayedAt;
  final int resumeMs;
  final DateTime? addedAt;

  MediaItem copyWith({
    String? name,
    String? folderId,
    bool? favorite,
    DateTime? lastPlayedAt,
    int? resumeMs,
    int? durationMs,
  }) {
    return MediaItem(
      id: id,
      name: name ?? this.name,
      storedName: storedName,
      kind: kind,
      sizeBytes: sizeBytes,
      durationMs: durationMs ?? this.durationMs,
      folderId: folderId ?? this.folderId,
      favorite: favorite ?? this.favorite,
      lastPlayedAt: lastPlayedAt ?? this.lastPlayedAt,
      resumeMs: resumeMs ?? this.resumeMs,
      addedAt: addedAt,
    );
  }

  Map<String, Object?> toJson() => {
    'id': id,
    'name': name,
    'storedName': storedName,
    'kind': kind.name,
    'sizeBytes': sizeBytes,
    'durationMs': durationMs,
    'folderId': folderId,
    'favorite': favorite,
    'lastPlayedAt': lastPlayedAt?.toIso8601String(),
    'resumeMs': resumeMs,
    'addedAt': addedAt?.toIso8601String(),
  };

  factory MediaItem.fromJson(Map<String, Object?> json) {
    return MediaItem(
      id: json['id']! as String,
      name: json['name']! as String,
      storedName: json['storedName']! as String,
      kind: MediaKind.values.byName(json['kind']! as String),
      sizeBytes: json['sizeBytes']! as int,
      durationMs: json['durationMs'] as int? ?? 0,
      folderId: json['folderId'] as String?,
      favorite: json['favorite'] as bool? ?? false,
      lastPlayedAt: DateTime.tryParse(json['lastPlayedAt'] as String? ?? ''),
      resumeMs: json['resumeMs'] as int? ?? 0,
      addedAt: DateTime.tryParse(json['addedAt'] as String? ?? ''),
    );
  }
}

class LibraryFolder {
  const LibraryFolder({required this.id, required this.name, this.parentId});

  final String id;
  final String name;
  final String? parentId;

  LibraryFolder copyWith({String? name, String? parentId}) => LibraryFolder(
    id: id,
    name: name ?? this.name,
    parentId: parentId ?? this.parentId,
  );

  Map<String, Object?> toJson() => {
    'id': id,
    'name': name,
    'parentId': parentId,
  };

  factory LibraryFolder.fromJson(Map<String, Object?> json) => LibraryFolder(
    id: json['id']! as String,
    name: json['name']! as String,
    parentId: json['parentId'] as String?,
  );
}

String formatBytes(int bytes) {
  if (bytes < 1024) return '$bytes B';
  const units = ['KB', 'MB', 'GB', 'TB'];
  var value = bytes.toDouble();
  var unit = -1;
  do {
    value /= 1024;
    unit++;
  } while (value >= 1024 && unit < units.length - 1);
  return '${value.toStringAsFixed(value >= 100 ? 0 : 1)} ${units[unit]}';
}

String formatDuration(int milliseconds) {
  final duration = Duration(milliseconds: milliseconds);
  final hours = duration.inHours;
  final minutes = duration.inMinutes.remainder(60).toString().padLeft(2, '0');
  final seconds = duration.inSeconds.remainder(60).toString().padLeft(2, '0');
  return hours > 0 ? '$hours:$minutes:$seconds' : '$minutes:$seconds';
}
