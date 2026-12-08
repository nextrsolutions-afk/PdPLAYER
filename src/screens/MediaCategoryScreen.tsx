import { useMemo, useState } from 'react';
import {
  ArrowUpDown,
  Clapperboard,
  Music,
  Plus,
  Search,
  X,
} from 'lucide-react';
import type { MediaItem, MediaKind } from '../models/media_item';
import type { LibraryController } from '../services/library_controller';
import { MediaTile } from '../components/MediaTile';

export type MediaSort = 'name' | 'added' | 'size';

interface MediaCategoryScreenProps {
  library: LibraryController;
  kind: MediaKind;
  onImport: () => void;
  onOpen: (queue: MediaItem[], index: number) => void;
}

export function MediaCategoryScreen({
  library,
  kind,
  onImport,
  onOpen,
}: MediaCategoryScreenProps) {
  const [query, setQuery] = useState('');
  const [searching, setSearching] = useState(false);
  const [sort, setSort] = useState<MediaSort>('name');
  const [sortMenuOpen, setSortMenuOpen] = useState(false);

  const title = kind === 'video' ? 'Videos' : 'Music';

  const items = useMemo(() => {
    const filtered = library
      .itemsFor({ kind })
      .filter((item) => item.name.toLowerCase().includes(query.toLowerCase()));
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
  }, [library, library.items, kind, query, sort]);

  return (
    <div className="flex flex-col min-h-full">
      <header className="sticky top-0 z-20 flex items-center justify-between gap-3 px-5 py-3 bg-[#F7F9F8]/90 dark:bg-[#0B1011]/90 backdrop-blur-md border-b border-[#E3E9E6]/70 dark:border-[#273132]/70">
        {searching ? (
          <input
            type="text"
            autoFocus
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Search this library"
            className="flex-1 bg-transparent text-base text-[#121917] dark:text-[#E6ECEA] placeholder:text-[#576762] dark:placeholder:text-[#8EA09B] focus:outline-none"
          />
        ) : (
          <h1 className="text-[19px] font-bold tracking-[0.01em] text-[#121917] dark:text-[#E6ECEA]">
            {title}
          </h1>
        )}

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            title={searching ? 'Close search' : 'Search'}
            aria-label={searching ? 'Close search' : 'Search'}
            onClick={() => {
              setSearching((prev) => !prev);
              setQuery('');
            }}
            className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5 transition-colors"
          >
            {searching ? (
              <X className="h-5 w-5" />
            ) : (
              <Search className="h-5 w-5" />
            )}
          </button>

          <div className="relative">
            <button
              type="button"
              title="Sort files"
              aria-label="Sort files"
              aria-expanded={sortMenuOpen}
              onClick={() => setSortMenuOpen((prev) => !prev)}
              className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5 transition-colors"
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
                      className={`flex w-full items-center justify-between px-4 py-2.5 text-left text-sm ${
                        sort === value
                          ? 'font-semibold text-[#118C57] dark:text-[#76E7B2]'
                          : 'text-[#121917] dark:text-[#E6ECEA]'
                      } hover:bg-black/5 dark:hover:bg-white/5`}
                    >
                      <span>{label}</span>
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
            onClick={onImport}
            className="flex h-11 w-11 items-center justify-center rounded-full text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5 transition-colors"
          >
            <Plus className="h-6 w-6" />
          </button>
        </div>
      </header>

      <main className="mx-auto w-full max-w-4xl flex-1 px-3 sm:px-5 pt-2 pb-28 md:pb-12">
        {items.length === 0 ? (
          <div className="flex flex-col items-center justify-center text-center px-6 py-20">
            {kind === 'video' ? (
              <Clapperboard className="h-14 w-14 text-[#118C57] dark:text-[#76E7B2]" />
            ) : (
              <Music className="h-14 w-14 text-[#118C57] dark:text-[#76E7B2]" />
            )}
            <h2 className="mt-4 text-xl font-bold text-[#121917] dark:text-[#E6ECEA]">
              {query.length === 0 ? `No ${title} yet` : 'No matches'}
            </h2>
            <p className="mt-2 max-w-sm text-sm text-[#576762] dark:text-[#8EA09B]">
              {query.length === 0
                ? 'Add files to your local library to see them here.'
                : 'Try another name.'}
            </p>
            {query.length === 0 && (
              <button
                type="button"
                onClick={onImport}
                className="mt-5 inline-flex items-center gap-2 rounded-full bg-[#76E7B2] px-5 py-2.5 text-sm font-semibold text-[#0B1011] hover:bg-[#64dba3] transition-colors"
              >
                <Plus className="h-4 w-4" />
                <span>Add media</span>
              </button>
            )}
          </div>
        ) : (
          <div className="divide-y divide-[#E3E9E6] dark:divide-[#273132]">
            {items.map((item, idx) => (
              <MediaTile
                key={item.id}
                item={item}
                onTap={() => onOpen(items, idx)}
                onFavorite={() => library.toggleFavorite(item.id)}
              />
            ))}
          </div>
        )}
      </main>
    </div>
  );
}
