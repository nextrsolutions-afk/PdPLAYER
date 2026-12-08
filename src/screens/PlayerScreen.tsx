import {
  type ChangeEvent,
  type PointerEvent as ReactPointerEvent,
  useCallback,
  useEffect,
  useRef,
  useState,
} from 'react';
import {
  AlertCircle,
  AudioLines,
  Clapperboard,
  Captions,
  Lock,
  LockOpen,
  Maximize2,
  Minimize2,
  Pause,
  PictureInPicture2,
  Play,
  RotateCcw,
  RotateCw,
  SkipBack,
  SkipForward,
  X,
} from 'lucide-react';
import { formatDuration, type MediaItem } from '../models/media_item';
import { resumePositionForAudio } from '../services/audio_resume';
import type { LibraryController } from '../services/library_controller';
import {
  levelForVerticalDrag,
  seekTargetForDrag,
  seekTargetForTap,
} from '../services/playback_gestures';
import {
  parseSubtitleCues,
  subtitleCueAt,
  type SubtitleCue,
} from '../services/subtitles';

interface PlayerScreenProps {
  library: LibraryController;
  queue: MediaItem[];
  startIndex: number;
  onClose: () => void;
}

const SPEED_OPTIONS = [0.5, 0.75, 1.0, 1.25, 1.5, 2.0] as const;

export function PlayerScreen({
  library,
  queue,
  startIndex,
  onClose,
}: PlayerScreenProps) {
  const [index, setIndex] = useState(() =>
    Math.min(Math.max(0, startIndex), Math.max(0, queue.length - 1)),
  );
  const item = queue[index];

  const containerRef = useRef<HTMLDivElement>(null);
  const videoRef = useRef<HTMLVideoElement>(null);
  const audioRef = useRef<HTMLAudioElement>(null);
  const subtitleInputRef = useRef<HTMLInputElement>(null);

  const [mediaUrl, setMediaUrl] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [isPlaying, setIsPlaying] = useState(false);
  const [positionMs, setPositionMs] = useState(0);
  const [durationMs, setDurationMs] = useState(item?.durationMs ?? 0);
  const [scrubMs, setScrubMs] = useState<number | null>(null);

  const [controlsVisible, setControlsVisible] = useState(true);
  const [locked, setLocked] = useState(false);
  const [speed, setSpeed] = useState<number>(1.0);
  const [speedMenuOpen, setSpeedMenuOpen] = useState(false);
  const [subtitleMenuOpen, setSubtitleMenuOpen] = useState(false);
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [isPip, setIsPip] = useState(false);

  const [brightness, setBrightness] = useState(1.0);
  const [volume, setVolume] = useState(1.0);

  const [subtitleCues, setSubtitleCues] = useState<SubtitleCue[]>([]);
  const [activeSubtitle, setActiveSubtitle] = useState<string | null>(null);
  const [embeddedTracks, setEmbeddedTracks] = useState<
    { index: number; label: string; active: boolean }[]
  >([]);

  const [gestureMessage, setGestureMessage] = useState<string | null>(null);
  const [dragTargetMs, setDragTargetMs] = useState<number | null>(null);
  const [dragStartMs, setDragStartMs] = useState<number>(0);

  const gestureTimerRef = useRef<number | null>(null);
  const tapTimerRef = useRef<number | null>(null);
  const lastTapRef = useRef<{ time: number; x: number } | null>(null);

  const pointerDragRef = useRef<{
    active: boolean;
    pointerId: number;
    startX: number;
    startY: number;
    mode: 'undecided' | 'horizontal' | 'vertical';
    startPosMs: number;
    isBrightness: boolean;
    startLevel: number;
    moved: boolean;
  } | null>(null);

  const activeElement = useCallback((): HTMLMediaElement | null => {
    if (!item) return null;
    return item.kind === 'audio' ? audioRef.current : videoRef.current;
  }, [item]);

  const showGestureMessage = useCallback((message: string) => {
    if (gestureTimerRef.current !== null) {
      window.clearTimeout(gestureTimerRef.current);
    }
    setGestureMessage(message);
    gestureTimerRef.current = window.setTimeout(() => {
      setGestureMessage(null);
    }, 850);
  }, []);

  const saveCurrentPosition = useCallback(() => {
    if (!item) return;
    const el = activeElement();
    if (!el || !Number.isFinite(el.currentTime)) return;
    library.saveResumePosition(item.id, Math.round(el.currentTime * 1000));
  }, [activeElement, item, library]);

  const updateSubtitleForTime = useCallback(
    (ms: number) => {
      const cue = subtitleCueAt(subtitleCues, ms)?.text ?? null;
      setActiveSubtitle(cue);
    },
    [subtitleCues],
  );

  const seekToMs = useCallback(
    (targetMs: number) => {
      const el = activeElement();
      if (!el) return;
      const clamped = Math.max(0, Math.min(targetMs, durationMs || targetMs));
      el.currentTime = clamped / 1000;
      setPositionMs(clamped);
      updateSubtitleForTime(clamped);
    },
    [activeElement, durationMs, updateSubtitleForTime],
  );

  // Load media object URL from IndexedDB when track changes
  useEffect(() => {
    if (!item) return;
    let cancelled = false;
    let createdUrl: string | null = null;

    setLoading(true);
    setError(null);
    setIsPlaying(false);
    setPositionMs(0);
    setDurationMs(item.durationMs || 0);
    setScrubMs(null);
    setSubtitleCues([]);
    setActiveSubtitle(null);
    setEmbeddedTracks([]);
    setMediaUrl(null);

    library
      .getMediaObjectUrl(item)
      .then((url) => {
        if (cancelled) {
          if (url) URL.revokeObjectURL(url);
          return;
        }
        if (!url) {
          setError('This media file is no longer available in local storage.');
          setLoading(false);
          return;
        }
        createdUrl = url;
        setMediaUrl(url);
      })
      .catch((err) => {
        if (cancelled) return;
        setError(
          `This file could not be played on this device.\n${err instanceof Error ? err.message : String(err)}`,
        );
        setLoading(false);
      });

    return () => {
      cancelled = true;
      if (createdUrl) URL.revokeObjectURL(createdUrl);
    };
  }, [item, library]);

  // Periodically persist resume position every 5 seconds
  useEffect(() => {
    const interval = window.setInterval(() => {
      saveCurrentPosition();
    }, 5000);
    return () => {
      window.clearInterval(interval);
      saveCurrentPosition();
    };
  }, [saveCurrentPosition]);

  // Listen to fullscreen and Picture-in-Picture state
  useEffect(() => {
    const onFsChange = () => {
      setIsFullscreen(Boolean(document.fullscreenElement));
    };
    const onLeavePip = () => {
      setIsPip(false);
    };
    const video = videoRef.current;
    document.addEventListener('fullscreenchange', onFsChange);
    video?.addEventListener('leavepictureinpicture', onLeavePip);
    return () => {
      document.removeEventListener('fullscreenchange', onFsChange);
      video?.removeEventListener('leavepictureinpicture', onLeavePip);
    };
  }, [mediaUrl]);

  const stepTrack = useCallback(
    (delta: number) => {
      const next = index + delta;
      if (next < 0 || next >= queue.length) return;
      saveCurrentPosition();
      setIndex(next);
    },
    [index, queue.length, saveCurrentPosition],
  );

  const togglePlayPause = useCallback(async () => {
    const el = activeElement();
    if (!el) return;
    if (el.paused) {
      try {
        await el.play();
      } catch (err) {
        setError(
          `Playback could not start.\n${err instanceof Error ? err.message : String(err)}`,
        );
      }
    } else {
      el.pause();
    }
  }, [activeElement]);

  // Media Session API for background/lock-screen controls
  useEffect(() => {
    if (!item || !('mediaSession' in navigator)) return;
    try {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: item.name,
        album: 'PD PLAYER',
      });
      navigator.mediaSession.setActionHandler('play', () => {
        void activeElement()?.play();
      });
      navigator.mediaSession.setActionHandler('pause', () => {
        activeElement()?.pause();
      });
      navigator.mediaSession.setActionHandler(
        'previoustrack',
        index > 0 ? () => stepTrack(-1) : null,
      );
      navigator.mediaSession.setActionHandler(
        'nexttrack',
        index < queue.length - 1 ? () => stepTrack(1) : null,
      );
    } catch {
      // Ignore MediaSession errors on unsupported browsers.
    }
    return () => {
      if ('mediaSession' in navigator) {
        try {
          navigator.mediaSession.setActionHandler('play', null);
          navigator.mediaSession.setActionHandler('pause', null);
          navigator.mediaSession.setActionHandler('previoustrack', null);
          navigator.mediaSession.setActionHandler('nexttrack', null);
        } catch {
          // Ignore cleanup errors.
        }
      }
    };
  }, [activeElement, index, item, queue.length, stepTrack]);

  // Keyboard shortcuts
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && !document.fullscreenElement) {
        saveCurrentPosition();
        onClose();
        return;
      }
      if (locked) return;
      if (e.key === ' ') {
        e.preventDefault();
        void togglePlayPause();
      } else if (e.key === 'ArrowLeft') {
        e.preventDefault();
        const target = seekTargetForTap({
          positionMs,
          durationMs,
          offsetSeconds: -10,
        });
        seekToMs(target);
        showGestureMessage('−10 seconds');
      } else if (e.key === 'ArrowRight') {
        e.preventDefault();
        const target = seekTargetForTap({
          positionMs,
          durationMs,
          offsetSeconds: 10,
        });
        seekToMs(target);
        showGestureMessage('+10 seconds');
      } else if (e.key === 'ArrowUp') {
        e.preventDefault();
        const nextVol = Math.min(1, volume + 0.1);
        setVolume(nextVol);
        const el = activeElement();
        if (el) el.volume = nextVol;
        showGestureMessage(`Volume ${Math.round(nextVol * 100)}%`);
      } else if (e.key === 'ArrowDown') {
        e.preventDefault();
        const nextVol = Math.max(0, volume - 0.1);
        setVolume(nextVol);
        const el = activeElement();
        if (el) el.volume = nextVol;
        showGestureMessage(`Volume ${Math.round(nextVol * 100)}%`);
      } else if (e.key.toLowerCase() === 'l') {
        setLocked((prev) => {
          const next = !prev;
          setControlsVisible(!next);
          return next;
        });
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [
    activeElement,
    durationMs,
    locked,
    onClose,
    positionMs,
    saveCurrentPosition,
    seekToMs,
    showGestureMessage,
    togglePlayPause,
    volume,
  ]);

  const handleLoadedMetadata = () => {
    const el = activeElement();
    if (!el || !item) return;
    const durMs = Number.isFinite(el.duration)
      ? Math.round(el.duration * 1000)
      : 0;
    setDurationMs(durMs);
    el.playbackRate = speed;
    el.volume = volume;

    if (item.kind === 'audio') {
      const resumeAt = resumePositionForAudio(item, durMs);
      if (resumeAt !== null) {
        el.currentTime = resumeAt / 1000;
        setPositionMs(resumeAt);
      }
    } else if (
      item.resumeMs > 0 &&
      durMs > 3000 &&
      item.resumeMs < durMs - 3000
    ) {
      el.currentTime = item.resumeMs / 1000;
      setPositionMs(item.resumeMs);
    }

    // Detect any browser-exposed text tracks
    if (item.kind === 'video' && el instanceof HTMLVideoElement) {
      const tracks = Array.from(el.textTracks).map((track, idx) => ({
        index: idx,
        label:
          track.label || track.language || `Track ${idx + 1}`,
        active: track.mode === 'showing',
      }));
      setEmbeddedTracks(tracks);
    }

    library.recordOpened(item.id, durMs);
    setLoading(false);
    void el.play().catch(() => {
      // Autoplay might be blocked by browser policy; user can tap Play.
    });
  };

  const handleTimeUpdate = () => {
    const el = activeElement();
    if (!el) return;
    const currentMs = Math.round(el.currentTime * 1000);
    setPositionMs(currentMs);
    if (item?.kind === 'video') {
      updateSubtitleForTime(currentMs);
    }
  };

  const handleMediaError = () => {
    setError(
      'This file could not be played on this browser. Common web formats include MP4, WebM, MP3, AAC, WAV, and OGG.',
    );
    setLoading(false);
  };

  const handleSubtitleFile = async (e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    try {
      const text = await file.text();
      const cues = parseSubtitleCues(text);
      if (cues.length === 0) {
        throw new Error('No valid subtitle cues were found in that file.');
      }
      // Turn off any embedded tracks if switching to external file
      if (videoRef.current) {
        for (const track of Array.from(videoRef.current.textTracks)) {
          track.mode = 'disabled';
        }
        setEmbeddedTracks((prev) => prev.map((t) => ({ ...t, active: false })));
      }
      setSubtitleCues(cues);
      const currentCue = subtitleCueAt(cues, positionMs)?.text ?? null;
      setActiveSubtitle(currentCue);
      showGestureMessage('Subtitles loaded');
    } catch (err) {
      showGestureMessage(
        err instanceof Error ? err.message : 'Could not load subtitles',
      );
    }
  };

  const selectEmbeddedTrack = (trackIndex: number) => {
    const video = videoRef.current;
    if (!video) return;
    setSubtitleCues([]);
    setActiveSubtitle(null);
    const list = Array.from(video.textTracks);
    list.forEach((track, idx) => {
      track.mode = idx === trackIndex ? 'showing' : 'disabled';
    });
    setEmbeddedTracks(
      list.map((track, idx) => ({
        index: idx,
        label: track.label || track.language || `Track ${idx + 1}`,
        active: idx === trackIndex,
      })),
    );
  };

  const clearSubtitles = () => {
    setSubtitleCues([]);
    setActiveSubtitle(null);
    if (videoRef.current) {
      for (const track of Array.from(videoRef.current.textTracks)) {
        track.mode = 'disabled';
      }
      setEmbeddedTracks((prev) => prev.map((t) => ({ ...t, active: false })));
    }
  };

  const toggleFullscreen = async () => {
    const el = containerRef.current;
    if (!el) return;
    try {
      if (document.fullscreenElement) {
        await document.exitFullscreen();
      } else {
        await el.requestFullscreen();
      }
    } catch {
      // Ignore fullscreen denial.
    }
  };

  const togglePip = async () => {
    const video = videoRef.current;
    if (!video || !document.pictureInPictureEnabled) return;
    try {
      if (document.pictureInPictureElement) {
        await document.exitPictureInPicture();
        setIsPip(false);
      } else {
        await video.requestPictureInPicture();
        setIsPip(true);
      }
    } catch {
      showGestureMessage('Picture-in-Picture unavailable');
    }
  };

  // Gesture handling on surface
  const onPointerDown = (e: ReactPointerEvent<HTMLDivElement>) => {
    if (locked || loading || error) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const localX = e.clientX - rect.left;
    pointerDragRef.current = {
      active: true,
      pointerId: e.pointerId,
      startX: e.clientX,
      startY: e.clientY,
      mode: 'undecided',
      startPosMs: positionMs,
      isBrightness: localX < rect.width / 2,
      startLevel: localX < rect.width / 2 ? brightness : volume,
      moved: false,
    };
  };

  const onPointerMove = (e: ReactPointerEvent<HTMLDivElement>) => {
    const drag = pointerDragRef.current;
    if (!drag || !drag.active || drag.pointerId !== e.pointerId || locked) {
      return;
    }
    const dx = e.clientX - drag.startX;
    const dy = e.clientY - drag.startY;
    if (drag.mode === 'undecided') {
      if (Math.abs(dx) < 12 && Math.abs(dy) < 12) return;
      drag.moved = true;
      drag.mode = Math.abs(dx) >= Math.abs(dy) ? 'horizontal' : 'vertical';
      if (drag.mode === 'horizontal') {
        setDragStartMs(drag.startPosMs);
      }
    }

    const rect = e.currentTarget.getBoundingClientRect();
    if (drag.mode === 'horizontal') {
      const target = seekTargetForDrag({
        positionMs: drag.startPosMs,
        durationMs,
        dragDeltaX: dx,
        screenWidth: rect.width,
      });
      setDragTargetMs(target);
    } else if (drag.mode === 'vertical') {
      const level = levelForVerticalDrag({
        startLevel: drag.startLevel,
        dragDeltaY: dy,
        screenHeight: rect.height,
      });
      if (drag.isBrightness) {
        const clamped = Math.max(0.15, level);
        setBrightness(clamped);
        showGestureMessage(`Brightness ${Math.round(clamped * 100)}%`);
      } else {
        setVolume(level);
        const el = activeElement();
        if (el) el.volume = level;
        showGestureMessage(`Volume ${Math.round(level * 100)}%`);
      }
    }
  };

  const onPointerUp = (e: ReactPointerEvent<HTMLDivElement>) => {
    const drag = pointerDragRef.current;
    pointerDragRef.current = null;
    if (!drag || drag.pointerId !== e.pointerId) return;

    if (drag.mode === 'horizontal' && dragTargetMs !== null) {
      const target = dragTargetMs;
      setDragTargetMs(null);
      seekToMs(target);
      return;
    }
    setDragTargetMs(null);

    if (drag.moved || locked) return;

    // Handle single vs double tap
    const rect = e.currentTarget.getBoundingClientRect();
    const x = e.clientX - rect.left;
    const now = Date.now();
    const lastTap = lastTapRef.current;

    if (lastTap && now - lastTap.time < 280) {
      if (tapTimerRef.current !== null) {
        window.clearTimeout(tapTimerRef.current);
        tapTimerRef.current = null;
      }
      lastTapRef.current = null;

      if (x < rect.width * 0.34) {
        const target = seekTargetForTap({
          positionMs,
          durationMs,
          offsetSeconds: -10,
        });
        seekToMs(target);
        showGestureMessage('−10 seconds');
      } else if (x > rect.width * 0.66) {
        const target = seekTargetForTap({
          positionMs,
          durationMs,
          offsetSeconds: 10,
        });
        seekToMs(target);
        showGestureMessage('+10 seconds');
      } else {
        const wasPlaying = isPlaying;
        void togglePlayPause();
        showGestureMessage(wasPlaying ? 'Paused' : 'Playing');
      }
    } else {
      lastTapRef.current = { time: now, x };
      tapTimerRef.current = window.setTimeout(() => {
        lastTapRef.current = null;
        if (!locked) {
          setControlsVisible((prev) => !prev);
        }
      }, 280);
    }
  };

  if (!item) return null;

  const displayedPosMs = scrubMs ?? positionMs;
  const maxMs = Math.max(1, durationMs);
  const isAudio = item.kind === 'audio';
  const pipAvailable =
    !isAudio &&
    typeof document !== 'undefined' &&
    Boolean(document.pictureInPictureEnabled);

  const seekDeltaMs =
    dragTargetMs !== null ? dragTargetMs - dragStartMs : 0;

  return (
    <div
      ref={containerRef}
      role="dialog"
      aria-modal="true"
      aria-label={`Playing ${item.name}`}
      className="fixed inset-0 z-50 flex flex-col bg-black text-white select-none overflow-hidden"
    >
      <input
        ref={subtitleInputRef}
        type="file"
        accept=".srt,.vtt"
        onChange={handleSubtitleFile}
        className="hidden"
      />

      {/* Interactive gesture surface */}
      <div
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={onPointerUp}
        onPointerCancel={() => {
          pointerDragRef.current = null;
          setDragTargetMs(null);
        }}
        className="relative flex-1 flex items-center justify-center touch-none"
        style={{ filter: `brightness(${brightness})` }}
      >
        {isAudio ? (
          <>
            {mediaUrl && (
              <audio
                ref={audioRef}
                src={mediaUrl}
                onLoadedMetadata={handleLoadedMetadata}
                onTimeUpdate={handleTimeUpdate}
                onPlay={() => setIsPlaying(true)}
                onPause={() => {
                  setIsPlaying(false);
                  saveCurrentPosition();
                }}
                onEnded={() => {
                  setIsPlaying(false);
                  if (index < queue.length - 1) stepTrack(1);
                }}
                onError={handleMediaError}
              />
            )}
            <div className="flex flex-col items-center justify-center p-8 text-center">
              <div className="flex h-28 w-28 items-center justify-center rounded-3xl bg-[#76E7B2]/12 text-[#76E7B2]">
                <AudioLines className="h-14 w-14" />
              </div>
            </div>
          </>
        ) : mediaUrl ? (
          <video
            ref={videoRef}
            src={mediaUrl}
            playsInline
            onLoadedMetadata={handleLoadedMetadata}
            onTimeUpdate={handleTimeUpdate}
            onPlay={() => setIsPlaying(true)}
            onPause={() => {
              setIsPlaying(false);
              saveCurrentPosition();
            }}
            onEnded={() => {
              setIsPlaying(false);
              saveCurrentPosition();
            }}
            onError={handleMediaError}
            className="max-h-full max-w-full object-contain"
          />
        ) : (
          <Clapperboard className="h-20 w-20 text-[#76E7B2]" />
        )}

        {/* Loading indicator */}
        {loading && !error && (
          <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
            <div className="h-10 w-10 animate-spin rounded-full border-3 border-[#76E7B2]/30 border-t-[#76E7B2]" />
          </div>
        )}

        {/* Error state */}
        {error && (
          <div
            onPointerDown={(e) => e.stopPropagation()}
            className="absolute inset-0 z-30 flex items-center justify-center bg-black/85 p-8"
          >
            <div className="max-w-md text-center">
              <AlertCircle className="mx-auto h-11 w-11 text-[#76E7B2]" />
              <h2 className="mt-3.5 text-xl font-bold text-white">
                Playback failed
              </h2>
              <p className="mt-2 whitespace-pre-line text-sm text-white/70">
                {error}
              </p>
              <div className="mt-5 flex items-center justify-center gap-3">
                <button
                  type="button"
                  onClick={() => {
                    setError(null);
                    setLoading(true);
                    setIndex((prev) => prev);
                    const el = activeElement();
                    if (el) {
                      el.load();
                    }
                  }}
                  className="rounded-full bg-[#76E7B2]/20 px-5 py-2 text-sm font-semibold text-[#76E7B2] hover:bg-[#76E7B2]/30"
                >
                  Try again
                </button>
                <button
                  type="button"
                  onClick={() => {
                    saveCurrentPosition();
                    onClose();
                  }}
                  className="rounded-full px-5 py-2 text-sm font-medium text-white/80 hover:bg-white/10"
                >
                  Close
                </button>
              </div>
            </div>
          </div>
        )}

        {/* External subtitle cue overlay */}
        {activeSubtitle && !error && (
          <div
            className={`pointer-events-none absolute left-5 right-5 flex justify-center transition-all ${
              controlsVisible && !locked ? 'bottom-36' : 'bottom-8'
            }`}
          >
            <div className="max-w-2xl rounded-lg bg-black/75 px-3.5 py-2 text-center text-base sm:text-lg font-semibold text-white whitespace-pre-line">
              {activeSubtitle}
            </div>
          </div>
        )}

        {/* Horizontal seek drag overlay */}
        {dragTargetMs !== null && (
          <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
            <div className="rounded-2xl bg-black/75 px-6 py-3 text-xl font-bold text-white tabular-nums">
              {seekDeltaMs < 0 ? '−' : '+'}
              {formatDuration(Math.abs(seekDeltaMs))}
            </div>
          </div>
        )}

        {/* Gesture toast overlay */}
        {gestureMessage && dragTargetMs === null && (
          <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
            <div className="rounded-2xl bg-black/75 px-5 py-3 text-base font-bold text-white">
              {gestureMessage}
            </div>
          </div>
        )}

        {/* Locked unlock trigger */}
        {locked && !loading && !error && (
          <button
            type="button"
            title="Unlock controls"
            aria-label="Unlock controls"
            onPointerDown={(e) => e.stopPropagation()}
            onClick={(e) => {
              e.stopPropagation();
              setLocked(false);
              setControlsVisible(true);
            }}
            className="absolute right-5 top-8 z-30 flex h-11 w-11 items-center justify-center rounded-full bg-white/15 text-white backdrop-blur-md hover:bg-white/25"
          >
            <LockOpen className="h-5 w-5" />
          </button>
        )}

        {/* Player Controls Overlay */}
        {controlsVisible && !locked && !loading && !error && (
          <div
            onPointerDown={(e) => e.stopPropagation()}
            onPointerUp={(e) => e.stopPropagation()}
            onClick={(e) => e.stopPropagation()}
            className="absolute inset-0 z-20 flex flex-col justify-between bg-black/40"
          >
            {/* Top Bar */}
            <div className="flex items-center gap-2 px-3 pt-4 pb-2 sm:px-5">
              <button
                type="button"
                aria-label="Close player"
                onClick={() => {
                  saveCurrentPosition();
                  onClose();
                }}
                className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-white hover:bg-white/10"
              >
                <X className="h-6 w-6" />
              </button>

              <div className="min-w-0 flex-1 truncate text-sm sm:text-base font-semibold text-white">
                {item.name}
              </div>

              {!isAudio && (
                <div className="relative">
                  <button
                    type="button"
                    title="Subtitles"
                    aria-label="Subtitles"
                    onClick={() => setSubtitleMenuOpen((prev) => !prev)}
                    className="flex h-11 w-11 items-center justify-center rounded-full text-white hover:bg-white/10"
                  >
                    <Captions className="h-5 w-5" />
                  </button>
                  {subtitleMenuOpen && (
                    <>
                      <div
                        className="fixed inset-0 z-30"
                        onClick={() => setSubtitleMenuOpen(false)}
                      />
                      <div className="absolute right-0 top-full z-40 mt-1 w-56 rounded-2xl border border-white/10 bg-[#202627] py-1.5 shadow-2xl">
                        <button
                          type="button"
                          onClick={() => {
                            setSubtitleMenuOpen(false);
                            subtitleInputRef.current?.click();
                          }}
                          className="flex w-full items-center px-4 py-2.5 text-left text-sm text-white hover:bg-white/10"
                        >
                          Load SRT or VTT file
                        </button>
                        {embeddedTracks.map((track) => (
                          <button
                            key={track.index}
                            type="button"
                            onClick={() => {
                              setSubtitleMenuOpen(false);
                              selectEmbeddedTrack(track.index);
                            }}
                            className={`flex w-full items-center justify-between px-4 py-2.5 text-left text-sm hover:bg-white/10 ${
                              track.active ? 'text-[#76E7B2] font-semibold' : 'text-white'
                            }`}
                          >
                            <span className="truncate">{track.label}</span>
                          </button>
                        ))}
                        {(subtitleCues.length > 0 ||
                          embeddedTracks.some((t) => t.active)) && (
                          <button
                            type="button"
                            onClick={() => {
                              setSubtitleMenuOpen(false);
                              clearSubtitles();
                            }}
                            className="flex w-full items-center px-4 py-2.5 text-left text-sm text-white/80 hover:bg-white/10"
                          >
                            Turn subtitles off
                          </button>
                        )}
                      </div>
                    </>
                  )}
                </div>
              )}

              {pipAvailable && (
                <button
                  type="button"
                  title={isPip ? 'Exit Picture-in-Picture' : 'Picture-in-Picture'}
                  aria-label="Picture-in-Picture"
                  onClick={() => void togglePip()}
                  className="flex h-11 w-11 items-center justify-center rounded-full text-white hover:bg-white/10"
                >
                  <PictureInPicture2 className="h-5 w-5" />
                </button>
              )}

              <button
                type="button"
                title="Lock controls"
                aria-label="Lock controls"
                onClick={() => {
                  setLocked(true);
                  setControlsVisible(false);
                }}
                className="flex h-11 w-11 items-center justify-center rounded-full text-white hover:bg-white/10"
              >
                <Lock className="h-5 w-5" />
              </button>

              <button
                type="button"
                title={isFullscreen ? 'Exit fullscreen' : 'Fullscreen'}
                aria-label={isFullscreen ? 'Exit fullscreen' : 'Fullscreen'}
                onClick={() => void toggleFullscreen()}
                className="flex h-11 w-11 items-center justify-center rounded-full text-white hover:bg-white/10"
              >
                {isFullscreen ? (
                  <Minimize2 className="h-5 w-5" />
                ) : (
                  <Maximize2 className="h-5 w-5" />
                )}
              </button>
            </div>

            {/* Center Transport Controls */}
            <div className="flex items-center justify-center gap-8 sm:gap-10">
              {isAudio ? (
                <>
                  <button
                    type="button"
                    aria-label="Previous track"
                    disabled={index <= 0}
                    onClick={() => stepTrack(-1)}
                    className="flex h-12 w-12 items-center justify-center rounded-full text-white hover:bg-white/10 disabled:opacity-35"
                  >
                    <SkipBack className="h-7 w-7 fill-current" />
                  </button>

                  <button
                    type="button"
                    aria-label={isPlaying ? 'Pause' : 'Play'}
                    onClick={() => void togglePlayPause()}
                    className="flex h-16 w-16 items-center justify-center rounded-full bg-[#76E7B2] text-[#0B1011] shadow-lg hover:bg-[#64dba3] transition-transform active:scale-95"
                  >
                    {isPlaying ? (
                      <Pause className="h-8 w-8 fill-current" />
                    ) : (
                      <Play className="h-8 w-8 fill-current ml-0.5" />
                    )}
                  </button>

                  <button
                    type="button"
                    aria-label="Next track"
                    disabled={index >= queue.length - 1}
                    onClick={() => stepTrack(1)}
                    className="flex h-12 w-12 items-center justify-center rounded-full text-white hover:bg-white/10 disabled:opacity-35"
                  >
                    <SkipForward className="h-7 w-7 fill-current" />
                  </button>
                </>
              ) : (
                <>
                  <button
                    type="button"
                    aria-label="Rewind 10 seconds"
                    onClick={() =>
                      seekToMs(
                        seekTargetForTap({
                          positionMs,
                          durationMs,
                          offsetSeconds: -10,
                        }),
                      )
                    }
                    className="flex h-12 w-12 items-center justify-center rounded-full text-white hover:bg-white/10"
                  >
                    <RotateCcw className="h-7 w-7" />
                  </button>

                  <button
                    type="button"
                    aria-label={isPlaying ? 'Pause' : 'Play'}
                    onClick={() => void togglePlayPause()}
                    className="flex h-16 w-16 items-center justify-center rounded-full bg-[#76E7B2] text-[#0B1011] shadow-lg hover:bg-[#64dba3] transition-transform active:scale-95"
                  >
                    {isPlaying ? (
                      <Pause className="h-8 w-8 fill-current" />
                    ) : (
                      <Play className="h-8 w-8 fill-current ml-0.5" />
                    )}
                  </button>

                  <button
                    type="button"
                    aria-label="Forward 10 seconds"
                    onClick={() =>
                      seekToMs(
                        seekTargetForTap({
                          positionMs,
                          durationMs,
                          offsetSeconds: 10,
                        }),
                      )
                    }
                    className="flex h-12 w-12 items-center justify-center rounded-full text-white hover:bg-white/10"
                  >
                    <RotateCw className="h-7 w-7" />
                  </button>
                </>
              )}
            </div>

            {/* Bottom Scrubber & Speed Bar */}
            <div className="px-5 pb-5 pt-2 sm:px-7">
              <input
                type="range"
                aria-label="Seek position"
                min={0}
                max={maxMs}
                value={Math.min(displayedPosMs, maxMs)}
                onChange={(e) => setScrubMs(Number(e.target.value))}
                onPointerUp={() => {
                  if (scrubMs !== null) {
                    seekToMs(scrubMs);
                    setScrubMs(null);
                  }
                }}
                onKeyUp={() => {
                  if (scrubMs !== null) {
                    seekToMs(scrubMs);
                    setScrubMs(null);
                  }
                }}
                className="w-full accent-[#76E7B2] cursor-pointer h-1.5"
              />

              <div className="mt-2 flex items-center justify-between text-xs sm:text-sm tabular-nums">
                <span className="text-white/75">
                  {formatDuration(displayedPosMs)}
                </span>

                <div className="relative">
                  <button
                    type="button"
                    title="Playback speed"
                    onClick={() => setSpeedMenuOpen((prev) => !prev)}
                    className="rounded-lg px-3 py-1.5 font-medium text-white hover:bg-white/10"
                  >
                    {speed}×
                  </button>
                  {speedMenuOpen && (
                    <>
                      <div
                        className="fixed inset-0 z-30"
                        onClick={() => setSpeedMenuOpen(false)}
                      />
                      <div className="absolute bottom-full left-1/2 -translate-x-1/2 z-40 mb-2 w-24 rounded-2xl border border-white/10 bg-[#202627] py-1.5 shadow-2xl">
                        {SPEED_OPTIONS.map((opt) => (
                          <button
                            key={opt}
                            type="button"
                            onClick={() => {
                              setSpeed(opt);
                              const el = activeElement();
                              if (el) el.playbackRate = opt;
                              setSpeedMenuOpen(false);
                            }}
                            className={`flex w-full items-center justify-center px-3 py-2 text-sm hover:bg-white/10 ${
                              speed === opt
                                ? 'font-bold text-[#76E7B2]'
                                : 'text-white'
                            }`}
                          >
                            {opt}×
                          </button>
                        ))}
                      </div>
                    </>
                  )}
                </div>

                <span className="text-white/75">
                  {formatDuration(durationMs)}
                </span>
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
