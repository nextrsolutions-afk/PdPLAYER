import { useEffect, useState } from 'react';
import {
  Clapperboard,
  FolderOpen,
  Home,
  Music,
  SlidersHorizontal,
} from 'lucide-react';
import type { MediaItem } from '../models/media_item';
import {
  type LibraryController,
  ROOT_FOLDER_ID,
} from '../services/library_controller';
import { HomeScreen } from './HomeScreen';
import { MediaCategoryScreen } from './MediaCategoryScreen';
import { FileManagerScreen } from './FileManagerScreen';
import { SettingsScreen } from './SettingsScreen';
import { PlayerScreen } from './PlayerScreen';
import { ImportModal } from '../components/ImportModal';

type TabKey = 'home' | 'videos' | 'music' | 'files' | 'settings';

interface LibraryShellProps {
  library: LibraryController;
}

const DESTINATIONS: {
  key: TabKey;
  label: string;
  icon: typeof Home;
}[] = [
  { key: 'home', label: 'Home', icon: Home },
  { key: 'videos', label: 'Videos', icon: Clapperboard },
  { key: 'music', label: 'Music', icon: Music },
  { key: 'files', label: 'Files', icon: FolderOpen },
  { key: 'settings', label: 'Settings', icon: SlidersHorizontal },
];

export function LibraryShell({ library }: LibraryShellProps) {
  const [tab, setTab] = useState<TabKey>('home');
  const [importOpen, setImportOpen] = useState(false);
  const [importing, setImporting] = useState(false);
  const [importTargetFolder, setImportTargetFolder] =
    useState<string>(ROOT_FOLDER_ID);
  const [toast, setToast] = useState<string | null>(null);
  const [playerState, setPlayerState] = useState<{
    queue: MediaItem[];
    index: number;
  } | null>(null);

  useEffect(() => {
    if (!toast) return;
    const timer = window.setTimeout(() => setToast(null), 4000);
    return () => window.clearTimeout(timer);
  }, [toast]);

  const openImport = (folderId: string = ROOT_FOLDER_ID) => {
    setImportTargetFolder(folderId);
    setImportOpen(true);
  };

  const handleFilesSelected = async (files: File[]) => {
    setImporting(true);
    try {
      const issues = await library.importFiles(files, importTargetFolder);
      const importedCount = files.length - issues.length;
      if (issues.length === 0) {
        setToast(
          `Added ${importedCount} ${importedCount === 1 ? 'file' : 'files'} to your library.`,
        );
      } else {
        setToast(
          `Some files could not be imported: ${issues.map((i) => i.fileName).join(', ')}`,
        );
      }
    } catch (error) {
      setToast(
        `Could not import media: ${error instanceof Error ? error.message : String(error)}`,
      );
    } finally {
      setImporting(false);
    }
  };

  const openPlayer = (queue: MediaItem[], index: number) => {
    if (queue.length === 0) return;
    setPlayerState({ queue, index });
  };

  return (
    <div className="flex min-h-dvh bg-[#F7F9F8] dark:bg-[#0B1011] text-[#121917] dark:text-[#E6ECEA]">
      {/* Desktop NavigationRail (width >= 840px / md) */}
      <aside
        aria-label="Primary navigation"
        className="hidden md:flex w-20 shrink-0 flex-col items-center gap-2 border-r border-[#E3E9E6] dark:border-[#273132] bg-[#F7F9F8] dark:bg-[#101617] py-6 sticky top-0 h-dvh"
      >
        {DESTINATIONS.map(({ key, label, icon: Icon }) => {
          const active = tab === key;
          return (
            <button
              key={key}
              type="button"
              onClick={() => setTab(key)}
              className="group flex w-16 flex-col items-center gap-1 py-1.5 focus-visible:outline-none"
            >
              <span
                className={`flex h-8 w-14 items-center justify-center rounded-full transition-colors ${
                  active
                    ? 'bg-[#76E7B2]/25 text-[#118C57] dark:text-[#76E7B2]'
                    : 'text-[#576762] dark:text-[#8EA09B] group-hover:bg-black/5 dark:group-hover:bg-white/5'
                }`}
              >
                <Icon className="h-5 w-5" />
              </span>
              <span
                className={`text-xs font-medium ${
                  active
                    ? 'font-semibold text-[#121917] dark:text-[#E6ECEA]'
                    : 'text-[#576762] dark:text-[#8EA09B]'
                }`}
              >
                {label}
              </span>
            </button>
          );
        })}
      </aside>

      {/* Main Page Content */}
      <div className="flex-1 min-w-0 flex flex-col">
        {tab === 'home' && (
          <HomeScreen
            library={library}
            onImport={() => openImport(ROOT_FOLDER_ID)}
            onOpen={openPlayer}
          />
        )}
        {tab === 'videos' && (
          <MediaCategoryScreen
            library={library}
            kind="video"
            onImport={() => openImport(ROOT_FOLDER_ID)}
            onOpen={openPlayer}
          />
        )}
        {tab === 'music' && (
          <MediaCategoryScreen
            library={library}
            kind="audio"
            onImport={() => openImport(ROOT_FOLDER_ID)}
            onOpen={openPlayer}
          />
        )}
        {tab === 'files' && (
          <FileManagerScreen
            library={library}
            onImport={(folderId) => openImport(folderId ?? ROOT_FOLDER_ID)}
            onOpen={openPlayer}
            onNotify={(message) => setToast(message)}
          />
        )}
        {tab === 'settings' && <SettingsScreen library={library} />}
      </div>

      {/* Mobile Bottom NavigationBar */}
      <nav
        aria-label="Bottom navigation"
        className="md:hidden fixed bottom-0 left-0 right-0 z-30 grid grid-cols-5 border-t border-[#E3E9E6] dark:border-[#273132] bg-[#F7F9F8]/95 dark:bg-[#101617]/95 backdrop-blur-md pb-safe"
      >
        {DESTINATIONS.map(({ key, label, icon: Icon }) => {
          const active = tab === key;
          return (
            <button
              key={key}
              type="button"
              onClick={() => setTab(key)}
              className="flex flex-col items-center justify-center py-2.5 min-h-[56px]"
            >
              <span
                className={`flex h-7 w-12 items-center justify-center rounded-full transition-colors ${
                  active
                    ? 'bg-[#76E7B2]/25 text-[#118C57] dark:text-[#76E7B2]'
                    : 'text-[#576762] dark:text-[#8EA09B]'
                }`}
              >
                <Icon className="h-5 w-5" />
              </span>
              <span
                className={`mt-0.5 text-[11px] font-medium ${
                  active
                    ? 'font-semibold text-[#121917] dark:text-[#E6ECEA]'
                    : 'text-[#576762] dark:text-[#8EA09B]'
                }`}
              >
                {label}
              </span>
            </button>
          );
        })}
      </nav>

      <ImportModal
        open={importOpen}
        importing={importing}
        onClose={() => setImportOpen(false)}
        onFilesSelected={handleFilesSelected}
        onError={(message) => setToast(message)}
      />

      {playerState && (
        <PlayerScreen
          library={library}
          queue={playerState.queue}
          startIndex={playerState.index}
          onClose={() => setPlayerState(null)}
        />
      )}

      {toast && (
        <div
          role="status"
          aria-live="polite"
          className="fixed bottom-20 md:bottom-6 left-1/2 -translate-x-1/2 z-50 max-w-md w-[calc(100%-2rem)] rounded-2xl border border-[#273132] bg-[#151D1E] px-4 py-3 text-sm font-medium text-[#E6ECEA] shadow-2xl"
        >
          {toast}
        </div>
      )}
    </div>
  );
}
