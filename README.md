# PD PLAYER (Android)

PD PLAYER is a local-first, privacy-focused Android file manager and media library/player built with Kotlin, Jetpack Compose, Material Design 3, Room SQLite, and Jetpack Media3 (ExoPlayer). It lets you import or link local media and document files directly on-device without accounts, ads, subscriptions, or network uploads.

## Features

- **Home Dashboard & 7 File Categories**:
  - Samsung My Files–inspired home dashboard with search, settings, quick import CTA, all 7 categories (`Images`, `Audio`, `Videos`, `Documents`, `Installation files`, `Compressed files`, `Other files`), recent accessed/added files with async cached thumbnails, real `StatFs` device storage breakdown, extensible storage provider list (`Internal App Library`, `Linked Device Folders (SAF)`, extensible `CloudStorageProvider` boundary), and quick utilities (`Manage storage`, `Recycle Bin`, `Search`).
- **6-Tab Navigation & Utilities**:
  - Bottom `NavigationBar` (phones) / `NavigationRail` (tablets/foldables) across `Home`, `My Files`, `Media`, `Docs`, `Apps`, and `Settings` with state restoration (`rememberSaveable`), plus dedicated `ManageStorageScreen`, `RecycleBinScreen`, `CategoryFilesScreen`, `GlobalSearchScreen`, and `FilePreviewDialog`.
- **Structured Room SQLite Database & Non-Destructive Migration**:
  - Normalized Room v2 schema (`files`, `folders`, `file_metadata`, `playlists`, `playlist_items`, `file_access_permissions`, `user_preferences`, `storage_scan_history`) with explicit `MIGRATION_1_2` and automatic `JsonToRoomMigrator` from legacy `pd_player_library_v1.json`.
- **Local Private Library & SAF Folder Linking**:
  - Import files (`*/*`) or folders into app-private storage (`filesDir/media/`) via Android's Storage Access Framework (`OpenMultipleDocuments` / `OpenDocumentTree`) with SHA-256 duplicate detection.
  - Link external device folders persistently (`takePersistableUriPermission`) so media can be played in place without duplicating bytes, with graceful handling of revoked permissions.
  - Nested folders, rename, duplicate, move, multi-select batch move/soft-delete to Recycle Bin, restore/permanent delete, favorites, and saved playlists.
- **Jetpack Media3 ExoPlayer & Background Audio**:
  - Single-instance `MediaSessionService` (`PlaybackService`) for background audio playback, saved resume positions, playback speed (`0.5×`–`2.0×`), shuffle & repeat modes (`OFF`, `ALL`, `ONE`), queue management, embedded audio/subtitle tracks, external `.srt`/`.vtt` subtitles, touch gestures, control lock, and Android Picture-in-Picture (`PictureInPictureParams`).
- **Themes**: Switch between `System`, `Dark` (`#0B1011` / `#76E7B2`), and `Light` (`#F7F9F8` / `#118C57`) Material 3 themes in Settings.

## Building & Testing

```bash
./gradlew assembleDebug
./gradlew :app:testDebugUnitTest
```
