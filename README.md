# PD PLAYER

PD PLAYER is a local-first web media player and file manager built with React, TypeScript, Vite, and Tailwind CSS. It imports selected audio and video files or folders into the browser's private local storage (IndexedDB and `localStorage`) and plays them directly on-device without accounts, ads, or server uploads.

## Features

- **Local media library**: Import individual audio/video files or entire folders (via the File System Access API with `<input webkitdirectory>` fallback) into persistent IndexedDB storage.
- **Home, Videos, Music & File Manager views**: Pick up where you left off, browse recently added media, filter by Videos or Music, search by filename, and sort by name, date added, or file size.
- **Nested folders & file operations**: Create nested folders, rename folders/files, move single or multi-selected items between folders, duplicate items, favorite tracks, and delete items or folders (reparenting child folders and items cleanly).
- **Video & audio playback**: Resumes from saved playback positions, supports playback speed (`0.5×`–`2.0×`), queue stepping for audio, Media Session integration, Picture-in-Picture (where supported), fullscreen toggle, and keyboard shortcuts (`Space`, arrow keys, `L`).
- **Playback gestures & subtitles**: Horizontal drag seeking, double-tap left/right/center seek and play/pause, vertical drag brightness and volume controls, control lock, and external `.srt` / `.vtt` subtitle loading plus browser-exposed text tracks.
- **Themes**: Switch between `System`, `Dark`, and `Light` themes in Settings.

## Development

```bash
npm install
npm run dev
```

Build for production:

```bash
npm run build
```

Type-check:

```bash
npm run lint
```

## Project structure

```text
src/
  App.tsx
  main.tsx
  index.css
  models/media_item.ts
  services/
    audio_resume.ts
    external_media_picker.ts
    library_controller.ts
    media_storage.ts
    playback_gestures.ts
    subtitles.ts
  components/
    Dialogs.tsx
    ImportModal.tsx
    MediaTile.tsx
  screens/
    FileManagerScreen.tsx
    HomeScreen.tsx
    LibraryShell.tsx
    MediaCategoryScreen.tsx
    PlayerScreen.tsx
    SettingsScreen.tsx
```

## Browser format support

Actual codec playback depends on the user's browser media decoder. Standard web formats such as MP4, WebM, MP3, AAC, WAV, and OGG are broadly supported, while legacy containers like AVI or WMA may fail to decode depending on the browser.
