# PD PLAYER

PD PLAYER is being built as a local-first Android and iOS media player with a file manager. The current source foundation imports selected media into the app's private library, plays it through the platform player, and manages that imported library.

## Current state

- Source implementation for media import from selected files or a user-selected device folder, local library persistence, videos/music filters, nested folders, recents, favorites, search, sorting, multi-select, rename, duplicate, move between app folders, delete, playback resume, speed selection, horizontal seek gestures, double-tap seek/playback, vertical brightness/volume gestures, embedded audio-track selection where the platform exposes alternate tracks, external SRT/VTT subtitles, orientation toggle, and theme selection. Folder deletion reparents child folders and imported files to the deleted folder's parent, adding a suffix to child names when needed to prevent collisions. Existing flat folder indexes migrate to root-level folders. All 28 unit/widget tests pass, and `flutter analyze` reports no issues.
- Standard Android and iOS project shells are generated. Flutter 3.50.0 / Dart 3.14.0 are installed on D:. No Android SDK, Java, or adb is installed. The user chose not to accept Android SDK license terms, so no Android SDK platform packages or APK were installed/built.
- The generated iOS project currently targets iOS 15.0. It still needs a Mac with Xcode for a real iOS build.
- User-selected folder import now scans supported media in that folder and its subfolders, then imports app-private copies. Persistent folder access, background rescanning, and browsing provider folders in place are not implemented; the file manager still operates on app-imported copies.
- Audio files now use a background-capable player with Android media notification and iOS lock-screen/control-center support. Android video picture-in-picture has source support, including aspect-ratio handling and compact playback controls. Embedded audio-track selection uses the platform player when alternate tracks are exposed. iOS picture-in-picture and embedded subtitle-track selection remain pending. Native build and device behavior remain unverified.
- No APK, IPA, or device verification is claimed.

## Build prerequisites

For Android builds, install a compatible JDK and Android SDK, and accept the applicable Android SDK license terms. This chat stopped before that acceptance, so no APK is included. The current shell uses Flutter 3.50 and stores the Flutter SDK on D:. iOS builds require macOS, Xcode, and Apple's applicable signing setup.

The current dependencies are Flutter-published open-source packages (`material_ui`, `video_player`, `path_provider`, `shared_preferences`, `just_audio`, and `just_audio_background`) plus the MIT-licensed `file_picker`. They are free to use; no account, network service, ads, or paid API is required by the app. The app itself does not upload files; device backup behavior remains controlled by the operating system.

## Run and verify when the toolchain is available

On the inspected Windows PC, Flutter and its package cache are on D:. In PowerShell, set the paths and run the source checks:

```powershell
$env:PATH = 'D:\PDPlayerBuildTools\flutter\bin;' + $env:PATH
$env:PUB_CACHE = 'D:\PDPlayerBuildTools\pub-cache'
flutter pub get
flutter analyze
flutter test
```

The app-launch integration test is included as source, but it was not run. Do not run Android build or launch commands until the Android SDK is installed and its license terms are accepted. A physical device is also needed for playback checks. iOS builds require a Mac with Xcode and applicable signing setup.

The source includes unit, widget, and app-launch integration tests. The app-launch integration test is source-only; integration and playback checks need a connected device. No Android/ADB/MTP device appeared in the current Windows device listing.

## Project structure

```text
lib/
  app.dart
  main.dart
  models/media_item.dart
  services/library_controller.dart
  services/audio_resume.dart
  services/background_audio_playback.dart
  services/player_picture_in_picture.dart
  services/playback_gestures.dart
  screens/library_shell.dart
  screens/player_screen.dart
  widgets/media_tile.dart
test/
  app_navigation_test.dart
  media_item_test.dart
  media_tile_test.dart
  library_controller_test.dart
  playback_gestures_test.dart
  audio_resume_test.dart
integration_test/
  app_smoke_test.dart
```

## Format support

The app does not promise universal codec support. Actual playback depends on the device decoder and operating system. The current player uses Flutter's `video_player`, which delegates to ExoPlayer on Android and AVPlayer on iOS.
