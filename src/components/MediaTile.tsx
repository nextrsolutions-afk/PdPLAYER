import { useRef, useState } from 'react';
import {
  AudioLines,
  Check,
  Heart,
  MoreVertical,
  Play,
} from 'lucide-react';
import {
  formatBytes,
  formatDuration,
  type MediaItem,
} from '../models/media_item';

export type MediaTileAction =
  | 'details'
  | 'rename'
  | 'duplicate'
  | 'move'
  | 'delete';

interface MediaTileProps {
  item: MediaItem;
  onTap: () => void;
  onFavorite: () => void;
  onLongPress?: () => void;
  onMenu?: (action: MediaTileAction) => void;
  selected?: boolean;
  selectionMode?: boolean;
}

export function MediaTile({
  item,
  onTap,
  onFavorite,
  onLongPress,
  onMenu,
  selected = false,
  selectionMode = false,
}: MediaTileProps) {
  const [menuOpen, setMenuOpen] = useState(false);
  const longPressTimer = useRef<number | null>(null);
  const longPressTriggered = useRef(false);

  const clearLongPress = () => {
    if (longPressTimer.current !== null) {
      window.clearTimeout(longPressTimer.current);
      longPressTimer.current = null;
    }
  };

  const handlePointerDown = () => {
    if (!onLongPress) return;
    longPressTriggered.current = false;
    longPressTimer.current = window.setTimeout(() => {
      longPressTriggered.current = true;
      onLongPress();
    }, 450);
  };

  const handleClick = () => {
    if (longPressTriggered.current) {
      longPressTriggered.current = false;
      return;
    }
    onTap();
  };

  const menuItems: { action: MediaTileAction; label: string }[] = [
    { action: 'details', label: 'Details' },
    { action: 'rename', label: 'Rename' },
    { action: 'duplicate', label: 'Make a copy' },
    { action: 'move', label: 'Move to folder' },
    { action: 'delete', label: 'Delete' },
  ];

  return (
    <div
      className={`group relative flex items-center gap-3.5 px-4 py-2.5 rounded-2xl transition-colors select-none ${
        selected
          ? 'bg-[#76E7B2]/12 dark:bg-[#76E7B2]/14'
          : 'hover:bg-black/[0.035] dark:hover:bg-white/[0.04]'
      }`}
    >
      <button
        type="button"
        onClick={handleClick}
        onPointerDown={handlePointerDown}
        onPointerUp={clearLongPress}
        onPointerCancel={clearLongPress}
        onPointerLeave={clearLongPress}
        onContextMenu={(e) => {
          if (onLongPress) {
            e.preventDefault();
            onLongPress();
          }
        }}
        className="flex flex-1 min-w-0 items-center gap-3.5 text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#76E7B2] rounded-xl min-h-[44px]"
      >
        {selectionMode ? (
          <span
            aria-checked={selected}
            role="checkbox"
            className={`flex h-12 w-12 shrink-0 items-center justify-center rounded-[15px] border transition-colors ${
              selected
                ? 'border-[#76E7B2] bg-[#76E7B2] text-[#0B1011]'
                : 'border-[#C8D3CF] dark:border-[#2E3A3B] bg-transparent'
            }`}
          >
            {selected && <Check className="h-5 w-5 stroke-[2.5]" />}
          </span>
        ) : (
          <span className="flex h-12 w-12 shrink-0 items-center justify-center rounded-[15px] bg-[#16A368]/12 dark:bg-[#76E7B2]/14 text-[#118C57] dark:text-[#76E7B2]">
            {item.kind === 'video' ? (
              <Play className="h-5 w-5 fill-current" />
            ) : (
              <AudioLines className="h-5 w-5" />
            )}
          </span>
        )}

        <div className="min-w-0 flex-1">
          <div className="truncate text-[15px] font-medium text-[#121917] dark:text-[#E6ECEA]">
            {item.name}
          </div>
          <div className="mt-0.5 flex items-center gap-1.5 text-xs text-[#576762] dark:text-[#8EA09B] tabular-nums">
            <span>{item.kind === 'video' ? 'Video' : 'Audio'}</span>
            <span aria-hidden="true">·</span>
            <span>{formatBytes(item.sizeBytes)}</span>
            {item.durationMs > 0 && (
              <>
                <span aria-hidden="true">·</span>
                <span>{formatDuration(item.durationMs)}</span>
              </>
            )}
          </div>
        </div>
      </button>

      {!selectionMode && (
        <div className="flex items-center gap-0.5 shrink-0">
          <button
            type="button"
            title={item.favorite ? 'Remove from favorites' : 'Add to favorites'}
            aria-label={
              item.favorite ? 'Remove from favorites' : 'Add to favorites'
            }
            onClick={onFavorite}
            className={`flex h-11 w-11 items-center justify-center rounded-full transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#76E7B2] ${
              item.favorite
                ? 'text-[#118C57] dark:text-[#76E7B2]'
                : 'text-[#576762] dark:text-[#8EA09B] hover:bg-black/5 dark:hover:bg-white/5'
            }`}
          >
            <Heart
              className={`h-5 w-5 ${item.favorite ? 'fill-current' : ''}`}
            />
          </button>

          {onMenu && (
            <div className="relative">
              <button
                type="button"
                title="File actions"
                aria-label="File actions"
                aria-expanded={menuOpen}
                onClick={() => setMenuOpen((prev) => !prev)}
                className="flex h-11 w-11 items-center justify-center rounded-full text-[#576762] dark:text-[#8EA09B] hover:bg-black/5 dark:hover:bg-white/5 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#76E7B2]"
              >
                <MoreVertical className="h-5 w-5" />
              </button>

              {menuOpen && (
                <>
                  <div
                    className="fixed inset-0 z-30"
                    onClick={() => setMenuOpen(false)}
                  />
                  <div className="absolute right-0 top-full z-40 mt-1 w-48 rounded-2xl border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#1B2425] py-1.5 shadow-xl">
                    {menuItems.map((entry) => (
                      <button
                        key={entry.action}
                        type="button"
                        onClick={() => {
                          setMenuOpen(false);
                          onMenu(entry.action);
                        }}
                        className={`flex w-full items-center px-4 py-2.5 text-left text-sm transition-colors ${
                          entry.action === 'delete'
                            ? 'text-red-600 dark:text-red-400 hover:bg-red-500/10'
                            : 'text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5'
                        }`}
                      >
                        {entry.label}
                      </button>
                    ))}
                  </div>
                </>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
