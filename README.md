# PD PLAYER (Android)

PD PLAYER is a local-first, privacy-focused Android media library and player built with Kotlin, Jetpack Compose, Material Design 3, and Jetpack Media3 (ExoPlayer). It lets you import or link local audio and video files directly on-device without accounts, ads, subscriptions, or network uploads.

## Features

- **Local private library & SAF folder linking**:
  - Import individual audio/video files or entire folders into app-private storage (`filesDir/media/`) via Android's Storage Access Framework (`OpenMultipleDocuments` / `OpenDocumentTree`) with SHA-256 duplicate detection.
  - Link external device folders persistently (`takePersistableUriPermission`) so media can be played in place without duplicating bytes, with graceful handling of revoked permissions.
- **Home, Videos, Music, File Manager & Settings**:
  - Pick up where you left off, browse recently added media, filter by Videos or Music, search by filename, and sort by name, date added, or file size.
  - Nested folders, rename, duplicate, move, multi-select batch move/delete, favorites, and saved playlists.
- **Jetpack Media3 ExoPlayer & Background Audio**:
  - Single-instance `MediaSessionService` (`PlaybackService`) for background audio playback and system lock-screen / notification controls.
  - Saved playback resume positions, playback speed (`0.5×`–`2.0×`), shuffle & repeat modes (`OFF`, `ALL`, `ONE`), and interactive playback queue sheet.
- **Embedded Tracks, Subtitles & Gestures**:
  - Native embedded audio-track and subtitle-track detection and switching via Media3 `Tracks`.
  - External `.srt` and `.vtt` subtitle loading via SAF.
  - Horizontal drag seeking, double-tap left/center/right seek and play/pause, vertical drag brightness (left) and volume (right) controls, control lock, and Android Picture-in-Picture (`PictureInPictureParams`).
- **Themes**: Switch between `System`, `Dark`, and `Light` Material 3 themes in Settings.

## Building & Testing

```bash
./gradlew assembleDebug
./gradlew :app:testDebugUnitTest
```
