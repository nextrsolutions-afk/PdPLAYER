import { AudioLines, Monitor, Moon, Shield, Sun } from 'lucide-react';
import { formatBytes } from '../models/media_item';
import type {
  LibraryController,
  ThemeMode,
} from '../services/library_controller';

interface SettingsScreenProps {
  library: LibraryController;
}

export function SettingsScreen({ library }: SettingsScreenProps) {
  const options: { value: ThemeMode; label: string; icon: typeof Monitor }[] = [
    { value: 'system', label: 'System', icon: Monitor },
    { value: 'dark', label: 'Dark', icon: Moon },
    { value: 'light', label: 'Light', icon: Sun },
  ];

  const totalCount = library.items.length;
  const totalBytes = library.totalStorageBytes;

  return (
    <div className="flex flex-col min-h-full">
      <header className="sticky top-0 z-20 flex items-center px-5 py-3.5 bg-[#F7F9F8]/90 dark:bg-[#0B1011]/90 backdrop-blur-md border-b border-[#E3E9E6]/70 dark:border-[#273132]/70">
        <h1 className="text-[19px] font-bold tracking-[0.01em] text-[#121917] dark:text-[#E6ECEA]">
          Settings
        </h1>
      </header>

      <main className="mx-auto w-full max-w-3xl flex-1 px-5 pt-5 pb-28 md:pb-12 space-y-6">
        <section>
          <h2 className="text-base font-bold text-[#121917] dark:text-[#E6ECEA] mb-2.5">
            Appearance
          </h2>
          <div className="rounded-[22px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-4">
            <div className="grid grid-cols-3 gap-1.5 rounded-2xl bg-[#F7F9F8] dark:bg-[#101617] p-1">
              {options.map(({ value, label, icon: Icon }) => {
                const active = library.themeMode === value;
                return (
                  <button
                    key={value}
                    type="button"
                    onClick={() => library.setThemeMode(value)}
                    className={`flex items-center justify-center gap-2 rounded-xl px-3 py-2.5 text-sm font-medium transition-colors whitespace-nowrap ${
                      active
                        ? 'bg-[#76E7B2] text-[#0B1011] font-semibold'
                        : 'text-[#576762] dark:text-[#8EA09B] hover:text-[#121917] dark:hover:text-[#E6ECEA]'
                    }`}
                  >
                    <Icon className="h-4 w-4 shrink-0" />
                    <span>{label}</span>
                  </button>
                );
              })}
            </div>
          </div>
        </section>

        <section>
          <h2 className="text-base font-bold text-[#121917] dark:text-[#E6ECEA] mb-2.5">
            Privacy and storage
          </h2>
          <div className="rounded-[22px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-5">
            <div className="flex items-start gap-4">
              <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-[#16A368]/12 dark:bg-[#76E7B2]/14 text-[#118C57] dark:text-[#76E7B2]">
                <Shield className="h-5 w-5" />
              </span>
              <div>
                <div className="text-[15px] font-semibold text-[#121917] dark:text-[#E6ECEA]">
                  Your library stays in the app
                </div>
                <p className="mt-1 text-sm text-[#576762] dark:text-[#8EA09B]">
                  PD PLAYER has no account, ads, or required network service.
                  The app does not upload your library.
                </p>
                <p className="mt-2 text-xs text-[#576762] dark:text-[#8EA09B] tabular-nums">
                  {totalCount} {totalCount === 1 ? 'file' : 'files'} stored
                  locally · {formatBytes(totalBytes)}
                </p>
              </div>
            </div>
          </div>
        </section>

        <section>
          <h2 className="text-base font-bold text-[#121917] dark:text-[#E6ECEA] mb-2.5">
            About
          </h2>
          <div className="rounded-[22px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-5">
            <div className="flex items-center gap-4">
              <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-[#16A368]/12 dark:bg-[#76E7B2]/14 text-[#118C57] dark:text-[#76E7B2]">
                <AudioLines className="h-5 w-5" />
              </span>
              <div>
                <div className="text-[15px] font-semibold text-[#121917] dark:text-[#E6ECEA]">
                  PD PLAYER
                </div>
                <div className="mt-0.5 text-sm text-[#576762] dark:text-[#8EA09B]">
                  Local media library · Version 0.1.0
                </div>
              </div>
            </div>
          </div>
        </section>
      </main>
    </div>
  );
}
