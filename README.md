# PD PLAYER (Android)

PD PLAYER is a local-first, privacy-focused Android media library and player built with Kotlin, Jetpack Compose, Material Design 3, and Jetpack Media3 (ExoPlayer). It lets you import or link local audio and video files directly on-device without accounts, ads, subscriptions, or network uploads.

## Features

- **Local private library & SAF folder linking**:
  - Import individual audio/video files or entire folders into app-private storage (`filesDir/media/`) via Android's Storage Access Framework (`OpenMultipleDocuments` / `OpenDocumentTree`) with SHA-256 duplicate detection and cancellable import jobs.
  - Link external device folders persistently (`takePersistableUriPermission`) through an extensible `MediaSourceProvider` abstraction so media plays in place without duplicating bytes, with graceful handling of revoked permissions.
- **Home, Videos, Music, File Manager & Settings**:
  - Global library search, Favorites strip, Pick up where you left off, and Recently added carousel on Home.
  - Filter chips (`All`, `Videos`, `Music`, `Favorites`, `In progress`), list/grid views, `Play all` / `Shuffle`, and sorting by name, date added, or file size.
  - Cached video frame previews and embedded album artwork (`MediaThumbnailCache`) with bounded memory + disk caching.
  - Nested folders, rename, duplicate, move, multi-select batch move/delete, favorites, and saved playlists.
- **Jetpack Media3 ExoPlayer & Background Audio**:
  - Single-instance `MediaSessionService` (`PlaybackService`) for background audio playback, dynamic `AudioAttributes`, noisy headphone disconnect handling, and lock-screen / notification artwork and controls.
  - Saved playback resume positions, playback speed (`0.5×`–`2.0×`), aspect ratio modes (`Fit`, `Fill`, `16:9`, `4:3`, `Stretch`), shuffle & repeat modes (`OFF`, `ALL`, `ONE`), interactive playback queue sheet, and actionable playback error recovery.
- **Embedded Tracks, Subtitles & Gestures**:
  - Native embedded audio-track and subtitle-track detection and switching via Media3 `Tracks`.
  - External `.srt` and `.vtt` subtitle loading via SAF, live sync offset adjustments, and configurable size, position, and contrast appearance.
  - Horizontal drag seeking, double-tap left/center/right seek and play/pause, vertical drag brightness (left) and volume (right) controls with HUD feedback, control lock, auto-hide controls (disabled during touch exploration/TalkBack), and Android Picture-in-Picture.
- **Settings & Reduced Motion**: Working defaults for theme (`System`, `Dark`, `Light`), sort, layout, playback speed, auto-resume, auto-play next, background audio, thumbnail generation, cache inspection/clearing, duplicate/delete/sync behavior, playback history clearing, and reduced-motion animations.

## Building & Testing

```bash
./gradlew assembleDebug
./gradlew assembleRelease
./gradlew :app:testDebugUnitTest
```
