# PD PLAYER technical assessment

## PC environment

| Item | Finding |
| --- | --- |
| OS / architecture | Windows 10, build 19045, AMD64 |
| Physical RAM | 5.9 GB total; 0.8 GB available during inspection |
| C: free space | 0.9 GB |
| Other visible volumes | D: 135.4 GB free, E: 277.0 GB free, F: 31.9 GB free, J: 294.2 GB free |
| Git | 2.56.0 available |
| Flutter / Dart | Flutter 3.50.0 / Dart 3.14.0 installed on D: (after initial inspection) |
| Java / Gradle / Android SDK / adb | Not found |
| Android Studio | Not found at the standard install location |
| Xcode / xcodebuild | Not available on Windows |

The initial checks did not find Flutter, Dart, Java, Gradle, Android SDK, adb, or Xcode. After D: access was approved, the verified Flutter 3.50.0 / Dart 3.14.0 SDK was installed there. The physical-memory value came from Windows' memory-status API. C: had 0.9 GB free during the initial inspection; the latest snapshot after setup showed 6.3 GB free on C: and 131.1 GB on D:. The Flutter SDK and pub cache remain on D:.

The free Flutter SDK was installed on D: after access to a dedicated tool directory was approved. No Android/ADB/MTP device appeared in the current Windows device listing, so device playback verification is unavailable here.

## Platform feasibility

- **Android:** Source development and local tests are feasible. Flutter is installed, but APK build was stopped before Android SDK license acceptance, as requested. No JDK, Android SDK platform packages, or connected phone are available. Android's system document picker/Storage Access Framework is the right path for user-granted file and folder access; it avoids requesting broad storage access for selected content.
- **iOS:** The standard iOS source shell is prepared, but a build cannot be performed on this Windows PC. A compatible Mac with Xcode is required. The generated project currently targets iOS 15.0. iOS document access must honor sandbox boundaries and security-scoped URL access; the app cannot browse the whole filesystem.
- **Distribution:** Android APK installation can be private. iOS installation and distribution still require Apple's applicable signing and provisioning rules. No IPA or signing success is claimed.

## Recommended architecture

Use Flutter for shared navigation, library state, file operations over app-owned imports, preferences, and controls. Keep video playback on `video_player`, which uses ExoPlayer on Android and AVPlayer on iOS. Audio-only playback uses `just_audio` with `just_audio_background` for system media controls and background playback. Embedded audio-track selection uses the public `video_player` APIs when the platform exposes alternate tracks. Android video picture-in-picture has source support through a native method channel; iOS picture-in-picture and embedded subtitle-track selection remain pending.

The chosen `video_player` 2.14.1 package requires Flutter 3.41/Dart 3.12 or newer and documents Android API 24 / iOS 13 minimums. The current stable Flutter 3.50 bundle meets that constraint. The lockfile resolves `just_audio` 0.10.6 and the pre-release `just_audio_background` 0.0.1-beta.17; both are free/open-source. The manifest allows `file_picker` 13.4.1 or later within v13; the lockfile resolves 13.5.0.

Use native user-selected access for files. Android's Storage Access Framework can grant persistent access to selected files or trees. On iOS, use `UIDocumentPickerViewController` and correctly manage security-scoped URLs and bookmarks. Migrate library metadata to SQLite before scaling to very large libraries; the initial foundation uses a compact local JSON index and app-private media copies.

## Free-budget limits

All selected packages are free/open-source and no paid backend is needed. Device codec support varies, especially for MKV, AVI, FLAC, and less common codecs. Background audio, Android video picture-in-picture, and embedded audio-track selection have source support; iOS picture-in-picture, embedded subtitle-track selection, and native device testing remain. Apple's signing and distribution rules still apply even when the app source and tools are free.

## Development phases

1. **Foundation (started):** Local import and playback, app-private library, folders, recents/favorites, file operations within the app library, navigation, themes, and base tests.
2. **Native storage:** Android SAF directory traversal and supported copy/move/delete operations; iOS document-provider directories, scoped access persistence, and provider capability handling.
3. **Playback controls:** Background audio, Android picture-in-picture, and embedded audio-track selection where supported have source implementations; iOS picture-in-picture and embedded subtitle-track selection remain. Gesture controls, orientation/lifecycle handling, and clear decoder errors have source support.
4. **Verification and release:** Unit/widget/integration/file-operation/permission/lifecycle/playback tests, low-memory and large-library profiling, Android APK build and physical-device verification, then iOS simulator/device build and signing on a Mac.

## Feature tracking

| Feature | Status |
| --- | --- |
| Local imported media playback | Implemented in source; not run here |
| Playback resume, speed/seek controls, horizontal seek and double-tap seek, vertical brightness/volume gestures, external SRT/VTT subtitles | Implemented in Flutter and Android/iOS source; helper logic tested; native build and device playback not run here |
| Local JSON library, nested folders, recents, favorites | Implemented in source; covered by 28 unit/widget tests; not run on a device here |
| Manage imported files (rename, duplicate, move, delete, multi-select) | Implemented in source; not run here |
| User-selected folder import | Implemented with Android SAF and iOS security-scoped folder access; Flutter tests pass, native builds/device behavior not verified |
| Persistent external folder access and full device library scanning | Pending native permission/bookmark and provider-browser work |
| Background audio with media controls for audio files | Implemented in source with `just_audio` and `just_audio_background`; native build and lock-screen/device behavior not verified |
| Embedded audio-track selection | Implemented with `video_player` on Android/iOS when alternate tracks are exposed; native build and device behavior not verified |
| Android video picture-in-picture | Implemented in Android and Flutter source with aspect-ratio handling and compact controls; native build and device behavior not verified |
| iOS picture-in-picture and embedded subtitle-track selection | Pending platform implementations; external SRT/VTT subtitles have source support |
| Automated and device tests | 28 unit/widget tests pass; `flutter analyze` clean; integration and native folder/playback checks require platform toolchains/devices |
| Android APK / iOS build | APK not built because Android SDK license acceptance was declined; iOS still requires a Mac |

## References

- [Flutter video playback recipe](https://docs.flutter.dev/cookbook/plugins/play-video)
- [Android picture-in-picture support](https://developer.android.com/develop/ui/views/picture-in-picture)
- [video_player audio-track APIs](https://pub.dev/documentation/video_player/latest/video_player/VideoPlayerController-class.html)
- [Android Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider)
- [Apple: providing access to directories](https://developer.apple.com/documentation/uikit/providing-access-to-directories)
- [video_player package and platform requirements](https://pub.dev/packages/video_player)
- [file_picker package](https://pub.dev/packages/file_picker)
