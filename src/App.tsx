import { useEffect, useState, useSyncExternalStore } from 'react';
import { libraryController } from './services/library_controller';
import { LibraryShell } from './screens/LibraryShell';

export function App() {
  const [, setTick] = useState(0);
  const [ready, setReady] = useState(libraryController.ready);

  useSyncExternalStore(
    libraryController.subscribe,
    () => {
      return libraryController;
    },
    () => libraryController,
  );

  useEffect(() => {
    const unsubscribe = libraryController.subscribe(() => {
      setTick((n) => n + 1);
    });
    void libraryController.initialize().then(() => {
      setReady(true);
    });
    return unsubscribe;
  }, []);

  // Sync Tailwind .dark class on <html> with library.themeMode
  useEffect(() => {
    const root = document.documentElement;
    const applyTheme = () => {
      const mode = libraryController.themeMode;
      const prefersDark = window.matchMedia(
        '(prefers-color-scheme: dark)',
      ).matches;
      const isDark = mode === 'dark' || (mode === 'system' && prefersDark);
      root.classList.toggle('dark', isDark);
    };

    applyTheme();
    const mediaQuery = window.matchMedia('(prefers-color-scheme: dark)');
    mediaQuery.addEventListener('change', applyTheme);
    return () => mediaQuery.removeEventListener('change', applyTheme);
  }, [libraryController.themeMode]);

  if (!ready) {
    return (
      <div className="flex min-h-dvh items-center justify-center bg-[#0B1011] text-[#76E7B2]">
        <div className="h-9 w-9 animate-spin rounded-full border-3 border-[#76E7B2]/30 border-t-[#76E7B2]" />
      </div>
    );
  }

  return <LibraryShell library={libraryController} />;
}

export default App;
