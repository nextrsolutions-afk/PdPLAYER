import { ArrowRight, Clapperboard, Play, Plus } from 'lucide-react';
import type { MediaItem } from '../models/media_item';
import type { LibraryController } from '../services/library_controller';
import { MediaTile } from '../components/MediaTile';

interface HomeScreenProps {
  library: LibraryController;
  onImport: () => void;
  onOpen: (queue: MediaItem[], index: number) => void;
}

export function HomeScreen({ library, onImport, onOpen }: HomeScreenProps) {
  const recent = library.recentlyPlayed.slice(0, 4);
  const added = library.recentlyAdded.slice(0, 5);

  return (
    <div className="flex flex-col min-h-full">
      <header className="sticky top-0 z-20 flex items-center justify-between gap-4 px-5 py-3.5 bg-[#F7F9F8]/90 dark:bg-[#0B1011]/90 backdrop-blur-md border-b border-[#E3E9E6]/70 dark:border-[#273132]/70">
        <div className="flex items-center gap-2.5 whitespace-nowrap shrink-0">
          <span className="flex h-[30px] w-[30px] items-center justify-center rounded-[10px] bg-[#76E7B2] text-[#0B1011]">
            <Play className="h-4 w-4 fill-current" />
          </span>
          <span className="text-[19px] font-bold tracking-[0.02em] text-[#121917] dark:text-[#E6ECEA]">
            PD PLAYER
          </span>
        </div>

        <button
          type="button"
          title="Add media"
          aria-label="Add media"
          onClick={onImport}
          className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#76E7B2]"
        >
          <Plus className="h-6 w-6" />
        </button>
      </header>

      <main className="mx-auto w-full max-w-4xl flex-1 px-5 pt-4 pb-28 md:pb-12">
        <h1 className="text-3xl sm:text-[34px] font-extrabold tracking-tight text-[#121917] dark:text-[#E6ECEA] [text-wrap:balance]">
          Your media, in one place.
        </h1>
        <p className="mt-2 text-base text-[#576762] dark:text-[#8EA09B]">
          A private library that stays on this device.
        </p>

        <button
          type="button"
          onClick={onImport}
          className="mt-6 w-full text-left rounded-[22px] border border-[#16A368]/15 dark:border-[#76E7B2]/20 bg-gradient-to-br from-[#76E7B2]/20 to-[#76E7B2]/5 p-5 sm:p-6 transition-transform active:scale-[0.99] hover:from-[#76E7B2]/25 hover:to-[#76E7B2]/10 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#76E7B2]"
        >
          <div className="flex items-center gap-4">
            <span className="flex h-[54px] w-[54px] shrink-0 items-center justify-center rounded-[18px] bg-[#16A368]/15 dark:bg-[#76E7B2]/18 text-[#118C57] dark:text-[#76E7B2]">
              <Plus className="h-7 w-7" />
            </span>
            <div className="min-w-0 flex-1">
              <div className="text-[17px] font-bold text-[#121917] dark:text-[#E6ECEA]">
                Add media to your library
              </div>
              <p className="mt-1 text-sm text-[#576762] dark:text-[#8EA09B] line-clamp-2">
                Choose audio or video files from this device or Files.
              </p>
            </div>
            <ArrowRight className="h-5 w-5 shrink-0 text-[#121917] dark:text-[#E6ECEA]" />
          </div>
        </button>

        {recent.length > 0 && (
          <section className="mt-8">
            <h2 className="text-xl font-bold text-[#121917] dark:text-[#E6ECEA] mb-2.5 px-1">
              Pick up where you left off
            </h2>
            <div className="divide-y divide-[#E3E9E6] dark:divide-[#273132]">
              {recent.map((item, idx) => (
                <MediaTile
                  key={item.id}
                  item={item}
                  onTap={() => onOpen(recent, idx)}
                  onFavorite={() => library.toggleFavorite(item.id)}
                />
              ))}
            </div>
          </section>
        )}

        {added.length > 0 && (
          <section className="mt-7">
            <h2 className="text-xl font-bold text-[#121917] dark:text-[#E6ECEA] mb-2.5 px-1">
              Recently added
            </h2>
            <div className="divide-y divide-[#E3E9E6] dark:divide-[#273132]">
              {added.map((item, idx) => (
                <MediaTile
                  key={item.id}
                  item={item}
                  onTap={() => onOpen(added, idx)}
                  onFavorite={() => library.toggleFavorite(item.id)}
                />
              ))}
            </div>
          </section>
        )}

        {library.items.length === 0 && (
          <div className="mt-10 flex flex-col items-center justify-center text-center px-6 py-10">
            <Clapperboard className="h-14 w-14 text-[#118C57] dark:text-[#76E7B2]" />
            <h2 className="mt-4 text-xl font-bold text-[#121917] dark:text-[#E6ECEA]">
              Your library is ready
            </h2>
            <p className="mt-2 max-w-md text-sm text-[#576762] dark:text-[#8EA09B]">
              Add music or video files from Files. PD PLAYER will keep a private
              copy in its local library.
            </p>
          </div>
        )}
      </main>
    </div>
  );
}
