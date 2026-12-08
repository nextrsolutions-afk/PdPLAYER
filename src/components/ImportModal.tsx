import { type ChangeEvent, useRef } from 'react';
import { FileAudio, FolderOpen, Loader2, X } from 'lucide-react';
import {
  filterSupportedMediaFiles,
  mediaAcceptAttribute,
  pickFolderMediaWithPicker,
  supportsDirectoryPicker,
} from '../services/external_media_picker';

interface ImportModalProps {
  open: boolean;
  importing: boolean;
  onClose: () => void;
  onFilesSelected: (files: File[]) => Promise<void>;
  onError: (message: string) => void;
}

export function ImportModal({
  open,
  importing,
  onClose,
  onFilesSelected,
  onError,
}: ImportModalProps) {
  const fileInputRef = useRef<HTMLInputElement>(null);
  const folderInputRef = useRef<HTMLInputElement>(null);

  if (!open && !importing) return null;

  const handleFileInput = async (e: ChangeEvent<HTMLInputElement>) => {
    const files = e.target.files ? Array.from(e.target.files) : [];
    e.target.value = '';
    if (files.length === 0) return;
    onClose();
    await onFilesSelected(files);
  };

  const handleFolderInput = async (e: ChangeEvent<HTMLInputElement>) => {
    const files = e.target.files ? Array.from(e.target.files) : [];
    e.target.value = '';
    if (files.length === 0) return;
    onClose();
    const supported = filterSupportedMediaFiles(files).map((entry) => entry.file);
    if (supported.length === 0) {
      onError('No supported media files were found.');
      return;
    }
    await onFilesSelected(supported);
  };

  const handleFolderClick = async () => {
    if (supportsDirectoryPicker()) {
      try {
        const staged = await pickFolderMediaWithPicker();
        if (staged === null) return;
        onClose();
        if (staged.length === 0) {
          onError('No supported media files were found.');
          return;
        }
        await onFilesSelected(staged.map((entry) => entry.file));
      } catch (error) {
        onClose();
        onError(
          `Could not import media: ${error instanceof Error ? error.message : String(error)}`,
        );
      }
      return;
    }
    folderInputRef.current?.click();
  };

  return (
    <>
      <input
        ref={fileInputRef}
        type="file"
        multiple
        accept={mediaAcceptAttribute()}
        onChange={handleFileInput}
        className="hidden"
      />
      <input
        ref={folderInputRef}
        type="file"
        webkitdirectory=""
        multiple
        onChange={handleFolderInput}
        className="hidden"
      />

      {importing ? (
        <div
          role="dialog"
          aria-modal="true"
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-xs p-4"
        >
          <div className="w-full max-w-sm rounded-[22px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-6 shadow-2xl">
            <div className="flex items-center gap-4">
              <Loader2 className="h-6 w-6 shrink-0 animate-spin text-[#118C57] dark:text-[#76E7B2]" />
              <p className="text-sm font-medium text-[#121917] dark:text-[#E6ECEA]">
                Copying media into your library…
              </p>
            </div>
          </div>
        </div>
      ) : (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="Add media"
          className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/60 backdrop-blur-xs sm:p-4"
          onClick={onClose}
        >
          <div
            className="w-full sm:max-w-md rounded-t-[26px] sm:rounded-[24px] border border-[#E3E9E6] dark:border-[#273132] bg-white dark:bg-[#151D1E] p-3 pb-6 sm:p-4 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between px-3 py-2">
              <h2 className="text-base font-bold text-[#121917] dark:text-[#E6ECEA]">
                Add media
              </h2>
              <button
                type="button"
                aria-label="Close"
                onClick={onClose}
                className="flex h-10 w-10 items-center justify-center rounded-full text-[#576762] dark:text-[#8EA09B] hover:bg-black/5 dark:hover:bg-white/5"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            <div className="mt-1 space-y-1">
              <button
                type="button"
                onClick={() => fileInputRef.current?.click()}
                className="flex w-full items-center gap-4 rounded-2xl px-3.5 py-3.5 text-left hover:bg-black/5 dark:hover:bg-white/5 transition-colors"
              >
                <span className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-[#16A368]/12 dark:bg-[#76E7B2]/14 text-[#118C57] dark:text-[#76E7B2]">
                  <FileAudio className="h-5 w-5" />
                </span>
                <div>
                  <div className="text-[15px] font-semibold text-[#121917] dark:text-[#E6ECEA]">
                    Choose media files
                  </div>
                  <div className="text-xs text-[#576762] dark:text-[#8EA09B]">
                    Pick individual audio or video files.
                  </div>
                </div>
              </button>

              <button
                type="button"
                onClick={handleFolderClick}
                className="flex w-full items-center gap-4 rounded-2xl px-3.5 py-3.5 text-left hover:bg-black/5 dark:hover:bg-white/5 transition-colors"
              >
                <span className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-[#16A368]/12 dark:bg-[#76E7B2]/14 text-[#118C57] dark:text-[#76E7B2]">
                  <FolderOpen className="h-5 w-5" />
                </span>
                <div>
                  <div className="text-[15px] font-semibold text-[#121917] dark:text-[#E6ECEA]">
                    Import a folder
                  </div>
                  <div className="text-xs text-[#576762] dark:text-[#8EA09B]">
                    Copy supported media from a folder and its subfolders.
                  </div>
                </div>
              </button>
            </div>
          </div>
        </div>
      )}
    </>
  );
}
