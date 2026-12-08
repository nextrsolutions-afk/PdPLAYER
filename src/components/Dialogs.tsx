import { useEffect, useState } from 'react';
import { Folder, X } from 'lucide-react';
import {
  formatBytes,
  formatDuration,
  type LibraryFolder,
  type MediaItem,
} from '../models/media_item';

interface TextPromptDialogProps {
  open: boolean;
  title: string;
  label: string;
  initialValue?: string;
  onCancel: () => void;
  onSave: (value: string) => void;
}

export function TextPromptDialog({
  open,
  title,
  label,
  initialValue = '',
  onCancel,
  onSave,
}: TextPromptDialogProps) {
  const [value, setValue] = useState(initialValue);

  useEffect(() => {
    if (open) setValue(initialValue);
  }, [open, initialValue]);

  if (!open) return null;

  return (
    <div
      role="dialog"
      aria-modal="true"
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-xs p-4"
      onClick={onCancel}
    >
      <form
        onSubmit={(e) => {
          e.preventDefault();
          onSave(value);
        }}
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-sm rounded-[22px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-6 shadow-2xl"
      >
        <h2 className="text-lg font-bold text-[#121917] dark:text-[#E6ECEA]">
          {title}
        </h2>
        <label className="mt-4 block text-xs font-medium text-[#576762] dark:text-[#8EA09B]">
          {label}
          <input
            type="text"
            autoFocus
            value={value}
            onChange={(e) => setValue(e.target.value)}
            className="mt-1.5 w-full rounded-2xl border border-[#E3E9E6] dark:border-[#273132] bg-[#F7F9F8] dark:bg-[#172021] px-4 py-3 text-sm text-[#121917] dark:text-[#E6ECEA] focus:outline-none focus:ring-2 focus:ring-[#76E7B2]"
          />
        </label>
        <div className="mt-6 flex justify-end gap-2">
          <button
            type="button"
            onClick={onCancel}
            className="rounded-xl px-4 py-2 text-sm font-medium text-[#576762] dark:text-[#8EA09B] hover:bg-black/5 dark:hover:bg-white/5"
          >
            Cancel
          </button>
          <button
            type="submit"
            className="rounded-xl bg-[#76E7B2] px-5 py-2 text-sm font-semibold text-[#0B1011] hover:bg-[#64dba3] transition-colors"
          >
            Save
          </button>
        </div>
      </form>
    </div>
  );
}

interface ConfirmDialogProps {
  open: boolean;
  title: string;
  message: string;
  onCancel: () => void;
  onConfirm: () => void;
}

export function ConfirmDialog({
  open,
  title,
  message,
  onCancel,
  onConfirm,
}: ConfirmDialogProps) {
  if (!open) return null;

  return (
    <div
      role="dialog"
      aria-modal="true"
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-xs p-4"
      onClick={onCancel}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-sm rounded-[22px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-6 shadow-2xl"
      >
        <h2 className="text-lg font-bold text-[#121917] dark:text-[#E6ECEA]">
          {title}
        </h2>
        <p className="mt-2 text-sm text-[#576762] dark:text-[#8EA09B]">
          {message}
        </p>
        <div className="mt-6 flex justify-end gap-2">
          <button
            type="button"
            onClick={onCancel}
            className="rounded-xl px-4 py-2 text-sm font-medium text-[#576762] dark:text-[#8EA09B] hover:bg-black/5 dark:hover:bg-white/5"
          >
            Cancel
          </button>
          <button
            type="button"
            onClick={onConfirm}
            className="rounded-xl bg-[#16A368]/15 dark:bg-[#76E7B2]/20 px-5 py-2 text-sm font-semibold text-[#118C57] dark:text-[#76E7B2] hover:bg-[#16A368]/25 dark:hover:bg-[#76E7B2]/30 transition-colors"
          >
            Confirm
          </button>
        </div>
      </div>
    </div>
  );
}

interface MoveToFolderDialogProps {
  open: boolean;
  folders: readonly LibraryFolder[];
  getFolderPath: (id: string) => LibraryFolder[];
  onCancel: () => void;
  onSelect: (folderId: string) => void;
}

export function MoveToFolderDialog({
  open,
  folders,
  getFolderPath,
  onCancel,
  onSelect,
}: MoveToFolderDialogProps) {
  if (!open) return null;

  return (
    <div
      role="dialog"
      aria-modal="true"
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-xs p-4"
      onClick={onCancel}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-sm rounded-[22px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-5 shadow-2xl"
      >
        <div className="flex items-center justify-between">
          <h2 className="text-lg font-bold text-[#121917] dark:text-[#E6ECEA]">
            Move to folder
          </h2>
          <button
            type="button"
            aria-label="Close"
            onClick={onCancel}
            className="flex h-9 w-9 items-center justify-center rounded-full text-[#576762] dark:text-[#8EA09B] hover:bg-black/5 dark:hover:bg-white/5"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="mt-3 max-h-72 overflow-y-auto space-y-1">
          {folders.map((folder) => {
            const path = getFolderPath(folder.id)
              .map((part) => part.name)
              .join(' / ');
            return (
              <button
                key={folder.id}
                type="button"
                onClick={() => onSelect(folder.id)}
                className="flex w-full items-center gap-3 rounded-xl px-3 py-2.5 text-left text-sm text-[#121917] dark:text-[#E6ECEA] hover:bg-black/5 dark:hover:bg-white/5 transition-colors"
              >
                <Folder className="h-4 w-4 shrink-0 text-[#118C57] dark:text-[#76E7B2]" />
                <span className="truncate">{path || folder.name}</span>
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
}

interface DetailsSheetProps {
  item: MediaItem | null;
  onClose: () => void;
}

export function DetailsSheet({ item, onClose }: DetailsSheetProps) {
  if (!item) return null;

  return (
    <div
      role="dialog"
      aria-modal="true"
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/60 backdrop-blur-xs sm:p-4"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="w-full sm:max-w-md rounded-t-[26px] sm:rounded-[24px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-6 shadow-2xl"
      >
        <div className="mx-auto mb-4 h-1 w-10 rounded-full bg-[#D0DBD7] dark:bg-[#2F3B3C] sm:hidden" />
        <div className="flex items-start justify-between gap-4">
          <h2 className="text-lg font-bold text-[#121917] dark:text-[#E6ECEA] break-words">
            {item.name}
          </h2>
          <button
            type="button"
            aria-label="Close"
            onClick={onClose}
            className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full text-[#576762] dark:text-[#8EA09B] hover:bg-black/5 dark:hover:bg-white/5"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
        <div className="mt-4 space-y-2 text-sm text-[#576762] dark:text-[#8EA09B] tabular-nums">
          <p>
            {item.kind === 'video' ? 'Video' : 'Audio'} ·{' '}
            {formatBytes(item.sizeBytes)}
          </p>
          {item.durationMs > 0 && (
            <p>Duration · {formatDuration(item.durationMs)}</p>
          )}
          <p>Stored inside PD PLAYER&apos;s private library.</p>
        </div>
      </div>
    </div>
  );
}
