# PD PLAYER Technical Architecture

## Platform & Stack

- **Target platform:** Native Android (`minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`).
- **UI & State:** Kotlin, Jetpack Compose, Material 3 (`PdPlayerTheme`), MVVM (`LibraryViewModel`, `FileToolsDelegate`, `StateFlow`).
- **Media Engine:** AndroidX Media3 (`ExoPlayer`, `MediaSessionService`, `ContentFrame`) supporting video/audio playback, speed, aspect ratio, embedded track selection, external SRT/VTT/ASS subtitles, background audio session & notification controls, and Picture-in-Picture (`MainActivity`).
- **Storage & File Management:**
  - App-private library (`files/library`, `files/media`, `files/.recycle_bin`) managed by `MediaStorage` and `LibraryRepository` (`pd_player_library_v2.json`).
  - Automatic shared device discovery via `DeviceStorageScanner` + `DevicePermissionHelper` (`MANAGE_EXTERNAL_STORAGE` on Android 11+ or scoped media permissions fallback) and interactive folder browser (`DeviceBrowserScreen`).
  - Storage Access Framework folder linking and browsing (`SafBrowserScreen`, `DocumentFile`).
  - Built-in analyzers & utilities: `StorageAnalyzer`, `DuplicateDetector` (SHA-256 incremental hashing), Large Files, Old Media, `ArchiveManager` (ZIP list/preview/create/extract with Zip-Slip path checks), `InstalledAppsRepository`, PDF viewer (`PdfRenderer`), image viewer, and text/code viewer (`DocumentHelper`).

## Automated Verification

Local JVM unit tests and Robolectric UI/repository suites live under `app/src/test/java/com/example/`:

- `PdPlayerUnitTest.kt`
- `LibraryRepositoryRobolectricTest.kt`
- `PdPlayerUiRobolectricTest.kt`
- `Phase2FileManagerRobolectricTest.kt`
- `DeviceStorageDiscoveryRobolectricTest.kt`
