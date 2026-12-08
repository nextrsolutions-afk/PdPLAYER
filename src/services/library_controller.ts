import {
  type LibraryFolder,
  type MediaItem,
  type MediaKind,
  mediaKindForName,
} from '../models/media_item';
import {
  copyMediaBlob,
  deleteMediaBlob,
  getMediaBlob,
  hasMediaBlob,
  saveMediaBlob,
} from './media_storage';

export const ROOT_FOLDER_ID = 'library-root';

const LIBRARY_STORAGE_KEY = 'pd_player_library_v1';
const THEME_STORAGE_KEY = 'pd_player_theme_mode';

export type ThemeMode = 'system' | 'dark' | 'light';

export interface ImportIssue {
  fileName: string;
  message: string;
}

interface PersistedLibraryPayload {
  items: MediaItem[];
  folders: LibraryFolder[];
}

export class LibraryController {
  private _items: MediaItem[] = [];
  private _folders: LibraryFolder[] = [{ id: ROOT_FOLDER_ID, name: 'Library' }];
  private _themeMode: ThemeMode = 'dark';
  private _listeners = new Set<() => void>();
  private _ready = false;

  get items(): readonly MediaItem[] {
    return this._items;
  }

  get folders(): readonly LibraryFolder[] {
    return this._folders;
  }

  get themeMode(): ThemeMode {
    return this._themeMode;
  }

  get ready(): boolean {
    return this._ready;
  }

  subscribe = (listener: () => void): (() => void) => {
    this._listeners.add(listener);
    return () => {
      this._listeners.delete(listener);
    };
  };

  private notify(): void {
    for (const listener of this._listeners) {
      listener();
    }
  }

  async initialize(): Promise<void> {
    if (this._ready) return;
    await this.load();
    this._ready = true;
    this.notify();
  }

  childFolders(parentId: string): LibraryFolder[] {
    return this._folders
      .filter((folder) => folder.parentId === parentId)
      .slice()
      .sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()));
  }

  folderPath(id: string): LibraryFolder[] {
    const byId = new Map<string, LibraryFolder>();
    for (const folder of this._folders) {
      byId.set(folder.id, folder);
    }
    let current = byId.get(id);
    if (!current) return [];
    const path: LibraryFolder[] = [];
    const visited = new Set<string>();
    while (current && !visited.has(current.id)) {
      visited.add(current.id);
      path.push(current);
      if (current.id === ROOT_FOLDER_ID) break;
      current = byId.get(current.parentId ?? ROOT_FOLDER_ID);
    }
    if (path.length === 0 || path[path.length - 1].id !== ROOT_FOLDER_ID) {
      const root = byId.get(ROOT_FOLDER_ID);
      return root ? [root] : [];
    }
    return path.reverse();
  }

  itemsFor(options?: {
    kind?: MediaKind;
    folderId?: string;
    favoritesOnly?: boolean;
    recentOnly?: boolean;
  }): MediaItem[] {
    const { kind, folderId, favoritesOnly = false, recentOnly = false } =
      options ?? {};
    const filtered = this._items.filter((item) => {
      if (kind && item.kind !== kind) return false;
      if (folderId && item.folderId !== folderId) return false;
      if (favoritesOnly && !item.favorite) return false;
      if (recentOnly && !item.lastPlayedAt) return false;
      return true;
    });
    if (recentOnly) {
      filtered.sort((a, b) => {
        const at = a.lastPlayedAt ? Date.parse(a.lastPlayedAt) : 0;
        const bt = b.lastPlayedAt ? Date.parse(b.lastPlayedAt) : 0;
        return bt - at;
      });
    } else {
      filtered.sort((a, b) =>
        a.name.toLowerCase().localeCompare(b.name.toLowerCase()),
      );
    }
    return filtered;
  }

  get recentlyPlayed(): MediaItem[] {
    return this.itemsFor({ recentOnly: true });
  }

  get recentlyAdded(): MediaItem[] {
    return this._items.slice().sort((a, b) => {
      const at = a.addedAt ? Date.parse(a.addedAt) : 0;
      const bt = b.addedAt ? Date.parse(b.addedAt) : 0;
      return bt - at;
    });
  }

  get totalStorageBytes(): number {
    return this._items.reduce((sum, item) => sum + item.sizeBytes, 0);
  }

  async getMediaObjectUrl(item: MediaItem): Promise<string | null> {
    const blob = await getMediaBlob(item.storedName);
    if (!blob) return null;
    return URL.createObjectURL(blob);
  }

  async importFiles(
    files: File[],
    folderId: string = ROOT_FOLDER_ID,
  ): Promise<ImportIssue[]> {
    const issues: ImportIssue[] = [];
    let imported = false;
    const targetFolderId = this._folders.some((f) => f.id === folderId)
      ? folderId
      : ROOT_FOLDER_ID;

    for (const file of files) {
      const kind = mediaKindForName(file.name);
      if (!kind) {
        issues.push({
          fileName: file.name,
          message: 'This file type is not supported by the library.',
        });
        continue;
      }

      const extension = file.name.includes('.')
        ? file.name.split('.').pop()!.toLowerCase()
        : 'media';
      const id = `${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}_${this._items.length}`;
      const storedName = `${id}.${extension}`;
      try {
        await saveMediaBlob(storedName, file);
        this._items = [
          ...this._items,
          {
            id,
            name: file.name,
            storedName,
            kind,
            sizeBytes: file.size,
            durationMs: 0,
            folderId: targetFolderId,
            favorite: false,
            resumeMs: 0,
            addedAt: new Date().toISOString(),
          },
        ];
        imported = true;
      } catch (error) {
        await deleteMediaBlob(storedName);
        issues.push({
          fileName: file.name,
          message: `Could not import this file: ${error instanceof Error ? error.message : String(error)}`,
        });
      }
    }

    if (imported) {
      this.save();
      this.notify();
    }
    return issues;
  }

  toggleFavorite(id: string): void {
    const index = this._items.findIndex((item) => item.id === id);
    if (index < 0) return;
    const next = [...this._items];
    next[index] = { ...next[index], favorite: !next[index].favorite };
    this._items = next;
    this.save();
    this.notify();
  }

  recordOpened(id: string, durationMs?: number): void {
    const index = this._items.findIndex((item) => item.id === id);
    if (index < 0) return;
    const next = [...this._items];
    next[index] = {
      ...next[index],
      lastPlayedAt: new Date().toISOString(),
      durationMs:
        typeof durationMs === 'number' && durationMs > 0
          ? Math.round(durationMs)
          : next[index].durationMs,
    };
    this._items = next;
    this.save();
    this.notify();
  }

  saveResumePosition(id: string, positionMs: number): void {
    const index = this._items.findIndex((item) => item.id === id);
    if (index < 0) return;
    const next = [...this._items];
    next[index] = {
      ...next[index],
      resumeMs: Math.max(0, Math.round(positionMs)),
    };
    this._items = next;
    this.save();
    this.notify();
  }

  renameItem(id: string, newName: string): void {
    const index = this._items.findIndex((item) => item.id === id);
    if (index < 0) return;
    const trimmed = newName.trim();
    if (!trimmed || trimmed.includes('/') || trimmed.includes('\\')) {
      throw new Error('Enter a valid file name.');
    }
    const currentName = this._items[index].name;
    const extension = currentName.includes('.')
      ? `.${currentName.split('.').pop()}`
      : '';
    const name =
      extension && !trimmed.toLowerCase().endsWith(extension.toLowerCase())
        ? `${trimmed}${extension}`
        : trimmed;
    if (
      this._items.some(
        (item) =>
          item.id !== id && item.name.toLowerCase() === name.toLowerCase(),
      )
    ) {
      throw new Error('A file with that name already exists in the library.');
    }
    const next = [...this._items];
    next[index] = { ...next[index], name };
    this._items = next;
    this.save();
    this.notify();
  }

  renameFolder(id: string, newName: string): void {
    if (id === ROOT_FOLDER_ID) {
      throw new Error('The Library folder cannot be renamed.');
    }
    const index = this._folders.findIndex((folder) => folder.id === id);
    if (index < 0) return;
    const name = newName.trim();
    if (!name || name.includes('/') || name.includes('\\')) {
      throw new Error('Enter a valid folder name.');
    }
    if (
      this._folders.some(
        (folder) =>
          folder.id !== id &&
          folder.parentId === this._folders[index].parentId &&
          folder.name.toLowerCase() === name.toLowerCase(),
      )
    ) {
      throw new Error('A folder with that name already exists.');
    }
    const next = [...this._folders];
    next[index] = { ...next[index], name };
    this._folders = next;
    this.save();
    this.notify();
  }

  createFolder(name: string, parentId: string = ROOT_FOLDER_ID): void {
    const trimmed = name.trim();
    if (!trimmed || trimmed.includes('/') || trimmed.includes('\\')) {
      throw new Error('Enter a valid folder name.');
    }
    if (!this._folders.some((folder) => folder.id === parentId)) {
      throw new Error('Choose a folder that still exists.');
    }
    if (
      this._folders.some(
        (folder) =>
          folder.parentId === parentId &&
          folder.name.toLowerCase() === trimmed.toLowerCase(),
      )
    ) {
      throw new Error('A folder with that name already exists.');
    }
    this._folders = [
      ...this._folders,
      {
        id: `folder_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`,
        name: trimmed,
        parentId,
      },
    ];
    this.save();
    this.notify();
  }

  deleteFolder(id: string): void {
    if (id === ROOT_FOLDER_ID) return;
    const folder = this._folders.find((f) => f.id === id);
    if (!folder) return;
    const parentId =
      folder.parentId && this._folders.some((f) => f.id === folder.parentId)
        ? folder.parentId
        : ROOT_FOLDER_ID;

    const remaining = this._folders.filter((f) => f.id !== id);
    for (let i = 0; i < remaining.length; i++) {
      if (remaining[i].parentId === id) {
        const name = this.availableFolderName(
          remaining[i].name,
          parentId,
          remaining[i].id,
          remaining,
        );
        remaining[i] = { ...remaining[i], name, parentId };
      }
    }
    this._folders = remaining;
    this._items = this._items.map((item) =>
      item.folderId === id ? { ...item, folderId: parentId } : item,
    );
    this.save();
    this.notify();
  }

  moveItems(ids: Iterable<string>, folderId: string): void {
    if (!this._folders.some((folder) => folder.id === folderId)) {
      throw new Error('Choose a folder that still exists.');
    }
    const selected = new Set(ids);
    this._items = this._items.map((item) =>
      selected.has(item.id) ? { ...item, folderId } : item,
    );
    this.save();
    this.notify();
  }

  async duplicateItem(id: string): Promise<void> {
    const source = this._items.find((item) => item.id === id);
    if (!source) return;
    const newId = `${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}_copy`;
    const ext = source.storedName.split('.').pop() ?? 'media';
    const storedName = `${newId}.${ext}`;
    const sizeBytes = await copyMediaBlob(source.storedName, storedName);
    this._items = [
      ...this._items,
      {
        id: newId,
        name: this.copyName(source.name),
        storedName,
        kind: source.kind,
        sizeBytes,
        durationMs: source.durationMs,
        folderId: source.folderId,
        favorite: false,
        resumeMs: 0,
        addedAt: new Date().toISOString(),
      },
    ];
    this.save();
    this.notify();
  }

  async deleteItems(ids: Iterable<string>): Promise<void> {
    const selected = new Set(ids);
    const removed = this._items.filter((item) => selected.has(item.id));
    for (const item of removed) {
      await deleteMediaBlob(item.storedName);
    }
    this._items = this._items.filter((item) => !selected.has(item.id));
    this.save();
    this.notify();
  }

  setThemeMode(mode: ThemeMode): void {
    this._themeMode = mode;
    try {
      localStorage.setItem(THEME_STORAGE_KEY, mode);
    } catch {
      // Ignore storage quota errors for preference persistence.
    }
    this.notify();
  }

  private copyName(name: string): string {
    const dot = name.lastIndexOf('.');
    if (dot <= 0) return `${name} copy`;
    return `${name.slice(0, dot)} copy${name.slice(dot)}`;
  }

  private availableFolderName(
    name: string,
    parentId: string,
    excludingId: string,
    folders: LibraryFolder[],
  ): string {
    let candidate = name;
    let suffix = 2;
    while (
      folders.some(
        (folder) =>
          folder.id !== excludingId &&
          folder.parentId === parentId &&
          folder.name.toLowerCase() === candidate.toLowerCase(),
      )
    ) {
      candidate = `${name} (${suffix})`;
      suffix++;
    }
    return candidate;
  }

  private async load(): Promise<void> {
    try {
      const savedTheme = localStorage.getItem(THEME_STORAGE_KEY);
      if (
        savedTheme === 'system' ||
        savedTheme === 'dark' ||
        savedTheme === 'light'
      ) {
        this._themeMode = savedTheme;
      }
    } catch {
      this._themeMode = 'dark';
    }

    try {
      const raw = localStorage.getItem(LIBRARY_STORAGE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw) as Partial<PersistedLibraryPayload>;
        const rawItems = Array.isArray(parsed.items) ? parsed.items : [];
        const rawFolders = Array.isArray(parsed.folders) ? parsed.folders : [];
        this._items = rawItems.map((item) => ({
          ...item,
          durationMs: item.durationMs ?? 0,
          favorite: Boolean(item.favorite),
          resumeMs: item.resumeMs ?? 0,
          folderId: item.folderId || ROOT_FOLDER_ID,
        }));
        this._folders = [
          { id: ROOT_FOLDER_ID, name: 'Library' },
          ...rawFolders
            .filter((folder) => folder.id !== ROOT_FOLDER_ID)
            .map((folder) => ({
              ...folder,
              parentId: folder.parentId ?? ROOT_FOLDER_ID,
            })),
        ];
        this.normalizeFolderParents();
      }
    } catch {
      this._items = [];
      this._folders = [{ id: ROOT_FOLDER_ID, name: 'Library' }];
    }

    // Verify stored blobs still exist in IndexedDB.
    const verified: MediaItem[] = [];
    for (const item of this._items) {
      if (await hasMediaBlob(item.storedName)) {
        verified.push(item);
      }
    }
    if (verified.length !== this._items.length) {
      this._items = verified;
      this.save();
    }
  }

  private normalizeFolderParents(): void {
    const seenIds = new Set<string>([ROOT_FOLDER_ID]);
    const filtered: LibraryFolder[] = [{ id: ROOT_FOLDER_ID, name: 'Library' }];
    for (const folder of this._folders) {
      if (folder.id === ROOT_FOLDER_ID || seenIds.has(folder.id)) continue;
      seenIds.add(folder.id);
      filtered.push(folder);
    }

    const ids = new Set(filtered.map((f) => f.id));
    for (let i = 1; i < filtered.length; i++) {
      const parentId = filtered[i].parentId;
      if (!parentId || !ids.has(parentId) || parentId === filtered[i].id) {
        filtered[i] = { ...filtered[i], parentId: ROOT_FOLDER_ID };
      }
    }

    for (let i = 1; i < filtered.length; i++) {
      const startId = filtered[i].id;
      const visited = new Set<string>([startId]);
      let parentId = filtered[i].parentId;
      let cycle = false;
      while (parentId && parentId !== ROOT_FOLDER_ID) {
        if (visited.has(parentId)) {
          cycle = true;
          break;
        }
        visited.add(parentId);
        const parent = filtered.find((f) => f.id === parentId);
        parentId = parent ? parent.parentId : ROOT_FOLDER_ID;
      }
      if (cycle) {
        filtered[i] = { ...filtered[i], parentId: ROOT_FOLDER_ID };
      }
    }

    this._folders = filtered;
    this._items = this._items.map((item) =>
      !item.folderId || !ids.has(item.folderId)
        ? { ...item, folderId: ROOT_FOLDER_ID }
        : item,
    );
  }

  private save(): void {
    try {
      const payload: PersistedLibraryPayload = {
        items: this._items,
        folders: this._folders.filter((folder) => folder.id !== ROOT_FOLDER_ID),
      };
      localStorage.setItem(LIBRARY_STORAGE_KEY, JSON.stringify(payload));
    } catch {
      // Ignore storage quota errors on metadata write.
    }
  }
}

export const libraryController = new LibraryController();
