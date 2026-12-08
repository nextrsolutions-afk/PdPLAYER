import { MEDIA_EXTENSIONS, mediaKindForName } from '../models/media_item';

export interface StagedMediaFile {
  name: string;
  file: File;
}

interface DirectoryHandleLike {
  kind: 'directory' | 'file';
  name: string;
  values(): AsyncIterable<DirectoryHandleLike | FileHandleLike>;
}

interface FileHandleLike {
  kind: 'file';
  name: string;
  getFile(): Promise<File>;
}

interface WindowWithDirectoryPicker extends Window {
  showDirectoryPicker?: (options?: {
    mode?: 'read' | 'readwrite';
  }) => Promise<DirectoryHandleLike>;
}

const MAX_FOLDER_DEPTH = 64;
const MAX_FOLDER_ENTRIES = 20_000;

export function supportsDirectoryPicker(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof (window as WindowWithDirectoryPicker).showDirectoryPicker === 'function'
  );
}

export async function pickFolderMediaWithPicker(): Promise<StagedMediaFile[] | null> {
  const picker = (window as WindowWithDirectoryPicker).showDirectoryPicker;
  if (!picker) return null;

  try {
    const rootHandle = await picker({ mode: 'read' });
    const collected: StagedMediaFile[] = [];
    let visitedEntries = 0;

    const walk = async (dir: DirectoryHandleLike, depth: number) => {
      if (depth > MAX_FOLDER_DEPTH) {
        throw new Error('The selected folder tree is too deep.');
      }
      for await (const entry of dir.values()) {
        visitedEntries++;
        if (visitedEntries > MAX_FOLDER_ENTRIES) {
          throw new Error('The selected folder contains too many entries.');
        }
        if (entry.kind === 'directory') {
          await walk(entry as DirectoryHandleLike, depth + 1);
        } else if (entry.kind === 'file') {
          if (mediaKindForName(entry.name) === null) continue;
          const file = await (entry as FileHandleLike).getFile();
          collected.push({ name: file.name, file });
        }
      }
    };

    await walk(rootHandle, 0);
    return collected;
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') {
      return null;
    }
    throw error;
  }
}

export function filterSupportedMediaFiles(files: FileList | File[]): StagedMediaFile[] {
  const list = Array.from(files);
  return list
    .filter((file) => mediaKindForName(file.name) !== null)
    .map((file) => ({ name: file.name, file }));
}

export function mediaAcceptAttribute(): string {
  return Array.from(MEDIA_EXTENSIONS)
    .map((ext) => `.${ext}`)
    .join(',');
}
