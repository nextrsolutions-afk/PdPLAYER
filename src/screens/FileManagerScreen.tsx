import { useMemo, useState } from 'react';
import {
  ArrowLeft,
  ArrowUpDown,
  CheckSquare,
  Folder,
  FolderInput,
  FolderOpen,
  FolderPlus,
  Heart,
  MoreVertical,
  Plus,
  Search,
  Trash2,
  X,
} from 'lucide-react';
import type { LibraryFolder, MediaItem } from '../models/media_item';
import {
  type LibraryController,
  ROOT_FOLDER_ID,
} from '../services/library_controller';
import { MediaTile, type MediaTileAction } from '../components/MediaTile';
import type { MediaSort } from './MediaCategoryScreen';
import {
  ConfirmDialog,
  DetailsSheet,
  MoveToFolderDialog,
  TextPromptDialog,
} from '../components/Dialogs';

type FileView = 'all' | 'folders' | 'recent' | 'favorites';

interface FileManagerScreenProps {
  library: LibraryController;
  onImport: (folderId?: string) => void;
  onOpen: (queue: MediaItem[], index: number) => void;
  onNotify: (message: string) => void;
}

export function FileManagerScreen({
  library,
  onImport,
  onOpen,
  onNotify,
}: FileManagerScreenProps) {
  const [view, setView] = useState<FileView>('all');
  const [sort, setSort] = useState<MediaSort>('name');
  const [folderId, setFolderId] = useState<string | null>(null);
  const [query, setQuery] = useState('');
  const [searching, setSearching] = useState(false);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [selectionActive, setSelectionActive] = useState(false);
  const [sortMenuOpen, setSortMenuOpen] = useState(false);
  const [folderMenuId, setFolderMenuId] = useState<string | null>(null);

  const [textDialog, setTextDialog] = useState<{
    title: string;
    label: string;
    initialValue?: string;
    onSave: (value: string) => void;
  } | null>(null);

  const [confirmDialog, setConfirmDialog] = useState<{
    title: string;
    message: string;
    onConfirm: () => Promise<void> | void;
  } | null>(null);

  const [moveIds, setMoveIds] = useState<string[] | null>(null);
  const [detailsItem, setDetailsItem] = useState<MediaItem | null>(null);

  const foldersMode = view === 'folders';
  const activeFolderId = foldersMode
    ? (folderId ?? ROOT_FOLDER_ID)
    : folderId;

  const activeFolder = activeFolderId
    ? library.folders.find((f) => f.id === activeFolderId) ?? null
    : null;

  const visible = useMemo(() => {
    let base: MediaItem[];
    if (foldersMode) {
      base = library.itemsFor({ folderId: folderId ?? ROOT_FOLDER_ID });
    } else if (folderId) {
      base = library.itemsFor({ folderId });
    } else {
      switch (view) {
        case 'recent':
          base = library.recentlyPlayed;
          break;
        case 'favorites':
          base = library.itemsFor({ favoritesOnly: true });
          break;
        default:
          base = library.itemsFor();
      }
    }

    const filtered = base.filter((item) =>
      item.name.toLowerCase().includes(query.toLowerCase()),
    );
    switch (sort) {
      case 'name':
        filtered.sort((a, b) =>
          a.name.toLowerCase().localeCompare(b.name.toLowerCase()),
        );
        break;
      case 'size':
        filtered.sort((a, b) => b.sizeBytes - a.sizeBytes);
        break;
      case 'added':
        filtered.sort((a, b) => {
          const at = a.addedAt ? Date.parse(a.addedAt) : 0;
          const bt = b.addedAt ? Date.parse(b.addedAt) : 0;
          return bt - at;
        });
        break;
    }
    return filtered;
  }, [library, library.items, foldersMode, folderId, view, query, sort]);

  const inSelectionMode = selectionActive || selected.size > 0;
  const heading = inSelectionMode
    ? `${selected.size} selected`
    : activeFolder?.name ?? 'File manager';

  const childFolders = foldersMode
    ? library.childFolders(activeFolderId ?? ROOT_FOLDER_ID)
    : [];

  const breadcrumbs =
    foldersMode && activeFolderId && activeFolderId !== ROOT_FOLDER_ID
      ? library.folderPath(activeFolderId)
      : [];

  const clearSelection = () => {
    setSelected(new Set());
    setSelectionActive(false);
  };

  const toggleSelect = (id: string) => {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      if (next.size === 0) setSelectionActive(false);
      return next;
    });
  };

  const goBackFolder = () => {
    const currentId = folderId ?? ROOT_FOLDER_ID;
    if (currentId === ROOT_FOLDER_ID) {
      setFolderId(null);
      clearSelection();
      return;
    }
    const current = library.folders.find((f) => f.id === currentId);
    setFolderId(current?.parentId ?? ROOT_FOLDER_ID);
    clearSelection();
  };

  const runAction = async (fn: () => Promise<void> | void) => {
    try {
      await fn();
    } catch (error) {
      onNotify(error instanceof Error ? error.message : String(error));
    }
  };

  const handleCreateFolder = () => {
    setTextDialog({
      title: 'New folder',
      label: 'Folder name',
      onSave: (name) => {
        setTextDialog(null);
        void runAction(() =>
          library.createFolder(name, folderId ?? ROOT_FOLDER_ID),
        );
      },
    });
  };

  const handleRenameFolder = (folder: LibraryFolder) => {
    setTextDialog({
      title: 'Rename folder',
      label: 'Folder name',
      initialValue: folder.name,
      onSave: (name) => {
        setTextDialog(null);
        void runAction(() => library.renameFolder(folder.id, name));
      },
    });
  };

  const handleDeleteFolder = (folder: LibraryFolder) => {
    setConfirmDialog({
      title: `Delete “${folder.name}”?`,
      message:
        'Items and subfolders will move to the parent folder. Duplicate folder names will get a suffix.',
      onConfirm: () => {
        setConfirmDialog(null);
        library.deleteFolder(folder.id);
      },
    });
  };

  const handleItemAction = (item: MediaItem, action: MediaTileAction) => {
    switch (action) {
      case 'details':
        setDetailsItem(item);
        break;
      case 'rename': {
        const dot = item.name.lastIndexOf('.');
        const base = dot > 0 ? item.name.slice(0, dot) : item.name;
        setTextDialog({
          title: 'Rename file',
          label: 'File name',
          initialValue: base,
          onSave: (name) => {
            setTextDialog(null);
            void runAction(() => library.renameItem(item.id, name));
          },
        });
        break;
      }
      case 'duplicate':
        void runAction(() => library.duplicateItem(item.id));
        break;
      case 'move':
        setMoveIds([item.id]);
        break;
      case 'delete':
        setConfirmDialog({
          title: `Delete “${item.name}”?`,
          message: 'This removes the imported copy from PD PLAYER.',
          onConfirm: async () => {
            setConfirmDialog(null);
            await runAction(() => library.deleteItems([item.id]));
          },
        });
        break;
    }
  };

  const handleDeleteSelected = () => {
    const count = selected.size;
    if (count === 0) return;
    setConfirmDialog({
      title: `Delete ${count} selected ${count === 1 ? 'file' : 'files'}?`,
      message: 'This removes the imported copies from PD PLAYER.',
      onConfirm: async () => {
        const ids = Array.from(selected);
        setConfirmDialog(null);
        await runAction(() => library.deleteItems(ids));
        clearSelection();
      },
    });
  };

  return (
    <div className="flex flex-col min-h-full">
      <header className="sticky top-0 z-20 flex items-center justify-between gap-3 px-4 sm:px-5 py-3 bg-[#F7F9F8]/90 dark:bg-[#0B1011]/90 backdrop-blur-md border-b border-[#E3E9E6]/70 dark:border-[#273132]/70">
        <div className="flex items-center gap-2 min-w-0 flex-1">
          {folderId && folderId !== ROOT_FOLDER_ID ? (
            <button
              type="button"
              title="Back to folders"
              aria-label="Back to folders"
              onClick={goBackFolder}
              className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5"
            >
              <ArrowLeft className="h-5 w-5" />
            </button>
          ) : inSelectionMode ? (
            <button
              type="button"
              title="Cancel selection"
              aria-label="Cancel selection"
              onClick={clearSelection}
              className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5"
            >
              <X className="h-5 w-5" />
            </button>
          ) : null}

          {searching ? (
            <input
              type="text"
              autoFocus
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Search files"
              className="flex-1 bg-transparent text-base text-[#121917] dark:text-[#E6ECEA] placeholder:text-[#576762] dark:placeholder:text-[#8EA09B] focus:outline-none"
            />
          ) : (
            <h1 className="truncate text-[19px] font-bold tracking-[0.01em] text-[#121917] dark:text-[#E6ECEA]">
              {heading}
            </h1>
          )}
        </div>

        <div className="flex items-center gap-1 shrink-0">
          {inSelectionMode ? (
            <>
              <button
                type="button"
                title="Move selected"
                aria-label="Move selected"
                disabled={selected.size === 0}
                onClick={() => setMoveIds(Array.from(selected))}
                className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5 disabled:opacity-40"
              >
                <FolderInput className="h-5 w-5" />
              </button>
              <button
                type="button"
                title="Delete selected"
                aria-label="Delete selected"
                disabled={selected.size === 0}
                onClick={handleDeleteSelected}
                className="flex h-11 w-11 items-center justify-center rounded-full text-red-600 dark:text-red-400 hover:bg-red-500/10 disabled:opacity-40"
              >
                <Trash2 className="h-5 w-5" />
              </button>
            </>
          ) : (
            <>
              <button
                type="button"
                title={searching ? 'Close search' : 'Search'}
                aria-label={searching ? 'Close search' : 'Search'}
                onClick={() => {
                  setSearching((prev) => !prev);
                  setQuery('');
                }}
                className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5"
              >
                {searching ? (
                  <X className="h-5 w-5" />
                ) : (
                  <Search className="h-5 w-5" />
                )}
              </button>

              {visible.length > 0 && (
                <button
                  type="button"
                  title="Select files"
                  aria-label="Select files"
                  onClick={() => setSelectionActive(true)}
                  className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5"
                >
                  <CheckSquare className="h-5 w-5" />
                </button>
              )}

              {foldersMode && (
                <button
                  type="button"
                  title="New folder"
                  aria-label="New folder"
                  onClick={handleCreateFolder}
                  className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5"
                >
                  <FolderPlus className="h-5 w-5" />
                </button>
              )}

              <div className="relative">
                <button
                  type="button"
                  title="Sort files"
                  aria-label="Sort files"
                  aria-expanded={sortMenuOpen}
                  onClick={() => setSortMenuOpen((prev) => !prev)}
                  className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5"
                >
                  <ArrowUpDown className="h-5 w-5" />
                </button>

                {sortMenuOpen && (
                  <>
                    <div
                      className="fixed inset-0 z-30"
                      onClick={() => setSortMenuOpen(false)}
                    />
                    <div className="absolute right-0 top-full z-40 mt-1 w-44 rounded-2xl border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#1B2425] py-1.5 shadow-xl">
                      {(
                        [
                          ['name', 'Name'],
                          ['added', 'Recently added'],
                          ['size', 'Largest first'],
                        ] as const
                      ).map(([value, label]) => (
                        <button
                          key={value}
                          type="button"
                          onClick={() => {
                            setSort(value);
                            setSortMenuOpen(false);
                          }}
                          className={`flex w-full items-center px-4 py-2.5 text-left text-sm ${
                            sort === value
                              ? 'font-semibold text-[#118C57] dark:text-[#76E7B2]'
                              : 'text-[#121917] dark:text-[#E6ECEA]'
                          } hover:bg-black/5 dark:hover:bg-white/5`}
                        >
                          {label}
                        </button>
                      ))}
                    </div>
                  </>
                )}
              </div>

              <button
                type="button"
                title="Add media"
                aria-label="Add media"
                onClick={() => onImport(activeFolderId ?? ROOT_FOLDER_ID)}
                className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5"
              >
                <Plus className="h-6 w-6" />
              </button>
            </>
          )}
        </div>
      </header>

      <main className="mx-auto w-full max-w-4xl flex-1 px-3 sm:px-5 pt-3 pb-28 md:pb-12">
        {(!folderId || folderId === ROOT_FOLDER_ID) && !searching && (
          <div className="mb-4 overflow-x-auto px-1">
            <div className="inline-flex items-center gap-1 rounded-2xl border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-1">
              {(
                [
                  ['all', 'All files'],
                  ['folders', 'Folders'],
                  ['recent', 'Recent'],
                  ['favorites', 'Favorites'],
                ] as const
              ).map(([value, label]) => (
                <button
                  key={value}
                  type="button"
                  onClick={() => {
                    setView(value);
                    setFolderId(value === 'folders' ? ROOT_FOLDER_ID : null);
                    clearSelection();
                  }}
                  className={`whitespace-nowrap shrink-0 rounded-xl px-4 py-2 text-xs sm:text-sm font-medium transition-colors ${
                    view === value
                      ? 'bg-[#76E7B2] text-[#0B1011] font-semibold'
                      : 'text-[#576762] dark:text-[#8EA09B] hover:text-[#121917] dark:hover:text-[#E6ECEA]'
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>
          </div>
        )}

        {breadcrumbs.length > 1 && (
          <nav
            aria-label="Folder path"
            className="mb-3 flex flex-wrap items-center gap-1.5 px-2 text-xs text-[#576762] dark:text-[#8EA09B]"
          >
            {breadcrumbs.map((part, idx) => (
              <span key={part.id} className="inline-flex items-center gap-1.5">
                {idx > 0 && <span aria-hidden="true">/</span>}
                <button
                  type="button"
                  onClick={() => {
                    setFolderId(part.id);
                    clearSelection();
                  }}
                  className={`hover:underline ${
                    idx === breadcrumbs.length - 1
                      ? 'font-semibold text-[#121917] dark:text-[#E6ECEA]'
                      : ''
                  }`}
                >
                  {part.name}
                </button>
              </span>
            ))}
          </nav>
        )}

        {foldersMode ? (
          childFolders.length === 0 && visible.length === 0 ? (
            <div className="flex flex-col items-center justify-center text-center px-6 py-20">
              <FolderOpen className="h-14 w-14 text-[#118C57] dark:text-[#76E7B2]" />
              <h2 className="mt-4 text-xl font-bold text-[#121917] dark:text-[#E6ECEA]">
                This folder is empty
              </h2>
              <p className="mt-2 max-w-sm text-sm text-[#576762] dark:text-[#8EA09B]">
                Add media or create a folder to organize your library.
              </p>
            </div>
          ) : (
            <div className="space-y-2.5">
              {childFolders.map((folder) => {
                const itemCount = library.items.filter(
                  (item) => item.folderId === folder.id,
                ).length;
                const subCount = library.childFolders(folder.id).length;
                return (
                  <div
                    key={folder.id}
                    className="relative flex items-center justify-between gap-3 rounded-[20px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] px-4 py-3"
                  >
                    <button
                      type="button"
                      onClick={() => {
                        setFolderId(folder.id);
                        clearSelection();
                      }}
                      className="flex flex-1 min-w-0 items-center gap-3.5 text-left"
                    >
                      <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-[#16A368]/12 dark:bg-[#76E7B2]/14 text-[#118C57] dark:text-[#76E7B2]">
                        <Folder className="h-5 w-5" />
                      </span>
                      <div className="min-w-0 flex-1">
                        <div className="truncate text-[15px] font-semibold text-[#121917] dark:text-[#E6ECEA]">
                          {folder.name}
                        </div>
                        <div className="mt-0.5 text-xs text-[#576762] dark:text-[#8EA09B] tabular-nums">
                          {itemCount} {itemCount === 1 ? 'item' : 'items'} ·{' '}
                          {subCount} {subCount === 1 ? 'folder' : 'folders'}
                        </div>
                      </div>
                    </button>

                    <div className="relative">
                      <button
                        type="button"
                        aria-label={`Folder actions for ${folder.name}`}
                        onClick={() =>
                          setFolderMenuId((prev) =>
                            prev === folder.id ? null : folder.id,
                          )
                        }
                        className="flex h-10 w-10 items-center justify-center rounded-full text-[#576762] dark:text-[#8EA09B] hover:bg-black/5 dark:hover:bg-white/5"
                      >
                        <MoreVertical className="h-5 w-5" />
                      </button>

                      {folderMenuId === folder.id && (
                        <>
                          <div
                            className="fixed inset-0 z-30"
                            onClick={() => setFolderMenuId(null)}
                          />
                          <div className="absolute right-0 top-full z-40 mt-1 w-40 rounded-2xl border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#1B2425] py-1.5 shadow-xl">
                            <button
                              type="button"
                              onClick={() => {
                                setFolderMenuId(null);
                                handleRenameFolder(folder);
                              }}
                              className="flex w-full items-center px-4 py-2.5 text-left text-sm text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5"
                            >
                              Rename
                            </button>
                            <button
                              type="button"
                              onClick={() => {
                                setFolderMenuId(null);
                                handleDeleteFolder(folder);
                              }}
                              className="flex w-full items-center px-4 py-2.5 text-left text-sm text-red-600 dark:text-red-400 hover:bg-red-500/10"
                            >
                              Delete folder
                            </button>
                          </div>
                        </>
                      )}
                    </div>
                  </div>
                );
              })}

              {visible.length > 0 && (
                <div className="divide-y divide-[#E3E9E6] dark:divide-[#273132] pt-1">
                  {visible.map((item, idx) => (
                    <MediaTile
                      key={item.id}
                      item={item}
                      selected={selected.has(item.id)}
                      selectionMode={inSelectionMode}
                      onLongPress={() => {
                        setSelectionActive(true);
                        setSelected((prev) => new Set(prev).add(item.id));
                      }}
                      onTap={() => {
                        if (inSelectionMode) {
                          toggleSelect(item.id);
                        } else {
                          onOpen(visible, idx);
                        }
                      }}
                      onFavorite={() => library.toggleFavorite(item.id)}
                      onMenu={(action) => handleItemAction(item, action)}
                    />
                  ))}
                </div>
              )}
            </div>
          )
        ) : visible.length === 0 ? (
          <div className="flex flex-col items-center justify-center text-center px-6 py-20">
            {view === 'favorites' ? (
              <Heart className="h-14 w-14 text-[#118C57] dark:text-[#76E7B2]" />
            ) : (
              <FolderOpen className="h-14 w-14 text-[#118C57] dark:text-[#76E7B2]" />
            )}
            <h2 className="mt-4 text-xl font-bold text-[#121917] dark:text-[#E6ECEA]">
              {library.items.length === 0
                ? 'No imported files yet'
                : 'Nothing here yet'}
            </h2>
            <p className="mt-2 max-w-sm text-sm text-[#576762] dark:text-[#8EA09B]">
              {library.items.length === 0
                ? 'Add media to make a local library. Imported files stay inside this app.'
                : 'Add a file or choose another section.'}
            </p>
            {library.items.length === 0 && (
              <button
                type="button"
                onClick={() => onImport(ROOT_FOLDER_ID)}
                className="mt-5 inline-flex items-center gap-2 rounded-full bg-[#76E7B2] px-5 py-2.5 text-sm font-semibold text-[#0B1011] hover:bg-[#64dba3] transition-colors"
              >
                <Plus className="h-4 w-4" />
                <span>Add media</span>
              </button>
            )}
          </div>
        ) : (
          <div className="divide-y divide-[#E3E9E6] dark:divide-[#273132]">
            {visible.map((item, idx) => (
              <MediaTile
                key={item.id}
                item={item}
                selected={selected.has(item.id)}
                selectionMode={inSelectionMode}
                onLongPress={() => {
                  setSelectionActive(true);
                  setSelected((prev) => new Set(prev).add(item.id));
                }}
                onTap={() => {
                  if (inSelectionMode) {
                    toggleSelect(item.id);
                  } else {
                    onOpen(visible, idx);
                  }
                }}
                onFavorite={() => library.toggleFavorite(item.id)}
                onMenu={(action) => handleItemAction(item, action)}
              />
            ))}
          </div>
        )}
      </main>

      <TextPromptDialog
        open={textDialog !== null}
        title={textDialog?.title ?? ''}
        label={textDialog?.label ?? ''}
        initialValue={textDialog?.initialValue}
        onCancel={() => setTextDialog(null)}
        onSave={(value) => textDialog?.onSave(value)}
      />

      <ConfirmDialog
        open={confirmDialog !== null}
        title={confirmDialog?.title ?? ''}
        message={confirmDialog?.message ?? ''}
        onCancel={() => setConfirmDialog(null)}
        onConfirm={() => {
          void confirmDialog?.onConfirm();
        }}
      />

      <MoveToFolderDialog
        open={moveIds !== null}
        folders={library.folders}
        getFolderPath={(id) => library.folderPath(id)}
        onCancel={() => setMoveIds(null)}
        onSelect={(targetFolderId) => {
          if (!moveIds) return;
          const ids = moveIds;
          setMoveIds(null);
          void runAction(() => {
            library.moveItems(ids, targetFolderId);
            clearSelection();
          });
        }}
      />

      <DetailsSheet item={detailsItem} onClose={() => setDetailsItem(null)} />
    </div>
  );
}
