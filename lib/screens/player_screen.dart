import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:file_picker/file_picker.dart';
import 'package:just_audio/just_audio.dart' as ja;
import 'package:just_audio_background/just_audio_background.dart' as bg;
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:video_player/video_player.dart';

import '../models/media_item.dart';
import '../services/library_controller.dart';
import '../services/audio_resume.dart';
import '../services/audio_track_labels.dart';
import '../services/background_audio_playback.dart';
import '../services/player_device_controls.dart';
import '../services/playback_gestures.dart';
import '../services/player_picture_in_picture.dart';
import '../services/subtitles.dart';

class PlayerScreen extends StatefulWidget {
  const PlayerScreen({
    required this.library,
    required this.queue,
    required this.startIndex,
    super.key,
  });

  final LibraryController library;
  final List<MediaItem> queue;
  final int startIndex;

  @override
  State<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends State<PlayerScreen>
    with WidgetsBindingObserver {
  VideoPlayerController? _player;
  ja.AudioPlayer? _audioPlayer;
  StreamSubscription<ja.PlayerState>? _audioStateSubscription;
  Timer? _saveTimer;
  Timer? _uiTimer;
  Timer? _pipControlsTimer;
  late int _index;
  bool _loading = true;
  bool _controlsVisible = true;
  bool _locked = false;
  bool _landscape = false;
  bool _isInPictureInPicture = false;
  bool _pipTransitionRequested = false;
  String? _error;
  double _speed = 1;
  Duration? _scrubPosition;
  double _dragDistance = 0;
  Duration? _dragStartPosition;
  Duration? _dragTarget;
  Offset? _doubleTapPosition;
  String? _gestureMessage;
  Timer? _gestureMessageTimer;
  double _brightness = 0.5;
  double _volume = 1;
  bool _brightnessLoaded = false;
  bool _brightnessDrag = false;
  double? _levelDragStart;
  double? _levelDragStartY;
  List<SubtitleCue> _subtitleCues = const [];
  String? _activeSubtitle;

  MediaItem get _item => widget.queue[_index];
  Duration get _position => _item.kind == MediaKind.audio
      ? _audioPlayer?.position ?? Duration.zero
      : _player?.value.position ?? Duration.zero;
  Duration get _duration => _item.kind == MediaKind.audio
      ? _audioPlayer?.duration ?? Duration(milliseconds: _item.durationMs)
      : _player?.value.duration ?? Duration.zero;
  bool get _isInitialized => _item.kind == MediaKind.audio
      ? _audioPlayer?.duration != null
      : _player?.value.isInitialized == true;
  bool get _isPlaying => _item.kind == MediaKind.audio
      ? _audioPlayer?.playing == true
      : _player?.value.isPlaying == true;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    if (Platform.isAndroid) {
      PlayerPictureInPicture.setModeListener(_onPictureInPictureChanged);
    }
    _index = widget.startIndex.clamp(0, widget.queue.length - 1).toInt();
    SystemChrome.setEnabledSystemUIMode(SystemUiMode.immersiveSticky);
    unawaited(_readBrightness());
    _loadItem();
    _saveTimer = Timer.periodic(
      const Duration(seconds: 5),
      (_) => _savePosition(),
    );
    _uiTimer = Timer.periodic(const Duration(milliseconds: 250), (_) {
      if (!mounted || !_isPlaying) return;
      if (_controlsVisible && !_locked) setState(() {});
      if (_item.kind == MediaKind.video) _updateSubtitleCue(_position);
    });
  }

  Future<void> _loadItem() async {
    final previousAudio = _audioPlayer;
    if (_item.kind != MediaKind.audio) {
      _audioPlayer = null;
      final audioToStop =
          previousAudio ??
          (BackgroundAudioPlayback.hasInstance
              ? BackgroundAudioPlayback.instance.player
              : null);
      await audioToStop?.stop();
      await _audioStateSubscription?.cancel();
      _audioStateSubscription = null;
    }
    final old = _player;
    _player = null;
    await old?.dispose();
    if (!mounted) return;
    setState(() {
      _loading = true;
      _error = null;
      _subtitleCues = const [];
      _activeSubtitle = null;
    });
    final item = _item;
    try {
      if (item.kind == MediaKind.audio) {
        final audio = BackgroundAudioPlayback.instance.player;
        _audioPlayer = audio;
        _audioStateSubscription ??= audio.playerStateStream.listen((_) {
          if (mounted) setState(() {});
        });
        final duration = await audio.setAudioSource(
          ja.AudioSource.file(
            widget.library.pathFor(item),
            tag: bg.MediaItem(
              id: item.id,
              title: item.name,
              album: 'PD PLAYER',
            ),
          ),
        );
        if (!mounted || item.id != _item.id || audio != _audioPlayer) return;
        final resumeAt = resumePositionForAudio(item, duration);
        if (resumeAt != null) await audio.seek(resumeAt);
        await audio.setSpeed(_speed);
        _volume = audio.volume;
        await widget.library.recordOpened(item.id, duration: duration);
        setState(() => _loading = false);
        _startAudio(audio);
        return;
      }

      final player = VideoPlayerController.file(
        File(widget.library.pathFor(item)),
      );
      _player = player;
      await player.initialize();
      if (!mounted || player != _player) return;
      _volume = player.value.volume;
      final resumeAt = Duration(milliseconds: item.resumeMs);
      if (item.resumeMs > 0 &&
          resumeAt < player.value.duration - const Duration(seconds: 3)) {
        await player.seekTo(resumeAt);
      }
      await player.setPlaybackSpeed(_speed);
      await widget.library.recordOpened(
        item.id,
        duration: player.value.duration,
      );
      await player.play();
      setState(() => _loading = false);
    } on Object catch (error) {
      if (!mounted) return;
      setState(() {
        _error = 'This file could not be played on this device.\n$error';
        _loading = false;
      });
    }
  }

  Future<void> _savePosition() async {
    final audio = _audioPlayer;
    if (_item.kind == MediaKind.audio && audio != null) {
      await widget.library.saveResumePosition(_item.id, audio.position);
      return;
    }
    final player = _player;
    if (player == null || !player.value.isInitialized) return;
    await widget.library.saveResumePosition(_item.id, player.value.position);
  }

  Future<void> _step(int delta) async {
    final next = _index + delta;
    if (next < 0 || next >= widget.queue.length) return;
    await _savePosition();
    setState(() {
      _index = next;
      _scrubPosition = null;
    });
    await _loadItem();
  }

  Future<void> _enterPictureInPicture() async {
    final player = _player;
    if (player?.value.isInitialized != true) return;
    setState(() => _pipTransitionRequested = true);
    final entered = await PlayerPictureInPicture.enter(
      player!.value.aspectRatio,
    );
    if (!mounted || entered) return;
    setState(() => _pipTransitionRequested = false);
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('Picture-in-picture is unavailable here.')),
    );
  }

  Future<void> _selectAudioTrack() async {
    final player = _player;
    if (player?.value.isInitialized != true) return;
    if (!player!.isAudioTrackSupportAvailable()) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Audio track selection is unavailable on this device.'),
        ),
      );
      return;
    }

    try {
      final tracks = await player.getAudioTracks();
      if (!mounted) return;
      if (tracks.length < 2) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('This video has no alternate audio tracks.'),
          ),
        );
        return;
      }

      final selectedTrackId = await showModalBottomSheet<String>(
        context: context,
        backgroundColor: const Color(0xFF202627),
        builder: (sheetContext) => SafeArea(
          child: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                const Padding(
                  padding: EdgeInsets.fromLTRB(20, 20, 20, 8),
                  child: Align(
                    alignment: Alignment.centerLeft,
                    child: Text(
                      'Audio tracks',
                      style: TextStyle(
                        color: Colors.white,
                        fontSize: 18,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                ),
                for (var index = 0; index < tracks.length; index++)
                  ListTile(
                    leading: Icon(
                      tracks[index].isSelected
                          ? Icons.radio_button_checked_rounded
                          : Icons.radio_button_unchecked_rounded,
                      color: const Color(0xFF76E7B2),
                    ),
                    title: Text(
                      audioTrackTitle(tracks[index], index),
                      style: const TextStyle(color: Colors.white),
                    ),
                    subtitle: audioTrackDescription(tracks[index]).isEmpty
                        ? null
                        : Text(
                            audioTrackDescription(tracks[index]),
                            style: const TextStyle(color: Colors.white70),
                          ),
                    onTap: () =>
                        Navigator.of(sheetContext).pop(tracks[index].id),
                  ),
              ],
            ),
          ),
        ),
      );
      if (selectedTrackId == null || !mounted) return;
      await player.selectAudioTrack(selectedTrackId);
    } on Object {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Could not load or change the audio track.'),
        ),
      );
    }
  }

  void _onPictureInPictureChanged(bool isInPictureInPicture) {
    if (!mounted) return;
    _pipControlsTimer?.cancel();
    setState(() {
      _isInPictureInPicture = isInPictureInPicture;
      _pipTransitionRequested = false;
      _controlsVisible = !isInPictureInPicture;
    });
  }

  void _showPictureInPictureControls() {
    _pipControlsTimer?.cancel();
    setState(() => _controlsVisible = true);
    _pipControlsTimer = Timer(const Duration(seconds: 3), () {
      if (mounted && _isInPictureInPicture) {
        setState(() => _controlsVisible = false);
      }
    });
  }

  void _beginSeekDrag(DragStartDetails details) {
    if (_locked || !_isInitialized) return;
    _dragDistance = 0;
    _dragStartPosition = _position;
    setState(() => _dragTarget = _position);
  }

  void _updateSeekDrag(DragUpdateDetails details) {
    final start = _dragStartPosition;
    if (_locked || !_isInitialized || start == null) return;
    _dragDistance += details.delta.dx;
    final target = seekTargetForDrag(
      position: start,
      duration: _duration,
      dragDeltaX: _dragDistance,
      screenWidth: MediaQuery.sizeOf(context).width,
    );
    setState(() => _dragTarget = target);
  }

  Future<void> _finishSeekDrag(DragEndDetails details) async {
    final target = _dragTarget;
    setState(() {
      _dragStartPosition = null;
      _dragTarget = null;
    });
    if (target == null || !_isInitialized) return;
    await _seekTo(target);
    _updateSubtitleCue(target);
  }

  Future<void> _handleDoubleTap() async {
    if (_locked) return;
    if (!_isInitialized) return;
    final width = MediaQuery.sizeOf(context).width;
    final x = _doubleTapPosition?.dx ?? width / 2;
    if (x < width * 0.34) {
      final target = seekTargetForTap(
        position: _position,
        duration: _duration,
        offsetSeconds: -10,
      );
      await _seekTo(target);
      _updateSubtitleCue(target);
      _showGestureMessage('−10 seconds');
    } else if (x > width * 0.66) {
      final target = seekTargetForTap(
        position: _position,
        duration: _duration,
        offsetSeconds: 10,
      );
      await _seekTo(target);
      _updateSubtitleCue(target);
      _showGestureMessage('+10 seconds');
    } else {
      final wasPlaying = _isPlaying;
      if (_item.kind == MediaKind.audio) {
        await _toggleAudioPlayback();
      } else {
        await _togglePlayback(_player, wasPlaying);
      }
      _showGestureMessage(wasPlaying ? 'Paused' : 'Playing');
    }
  }

  void _showGestureMessage(String message) {
    if (!mounted) return;
    _gestureMessageTimer?.cancel();
    _pipControlsTimer?.cancel();
    setState(() => _gestureMessage = message);
    _gestureMessageTimer = Timer(const Duration(milliseconds: 850), () {
      if (mounted) setState(() => _gestureMessage = null);
    });
  }

  Future<void> _readBrightness() async {
    try {
      final brightness = await PlayerDeviceControls.readBrightness();
      if (!mounted) return;
      setState(() {
        _brightness = brightness;
        _brightnessLoaded = true;
      });
    } on PlatformException {
      // Brightness gestures stay unavailable if the platform channel fails.
    }
  }

  void _beginLevelDrag(DragStartDetails details) {
    if (_locked) return;
    if (!_isInitialized) return;
    _brightnessDrag =
        details.localPosition.dx < MediaQuery.sizeOf(context).width / 2;
    if (_brightnessDrag && !_brightnessLoaded) return;
    _levelDragStart = _brightnessDrag
        ? _brightness
        : (_audioPlayer?.volume ?? _player?.value.volume ?? _volume);
    _levelDragStartY = details.localPosition.dy;
  }

  void _updateLevelDrag(DragUpdateDetails details) {
    final start = _levelDragStart;
    final startY = _levelDragStartY;
    if (_locked || start == null || startY == null) return;
    final level = levelForVerticalDrag(
      startLevel: start,
      dragDeltaY: details.localPosition.dy - startY,
      screenHeight: MediaQuery.sizeOf(context).height,
    );
    if (_brightnessDrag) {
      setState(() => _brightness = level);
      unawaited(_setDeviceBrightness(level));
      _showGestureMessage('Brightness ${(level * 100).round()}%');
    } else {
      setState(() => _volume = level);
      unawaited(_setPlayerVolume(level));
      _showGestureMessage('Volume ${(level * 100).round()}%');
    }
  }

  Future<void> _setDeviceBrightness(double value) async {
    try {
      await PlayerDeviceControls.setBrightness(value);
    } on PlatformException {
      // Keep playback available if the operating system rejects the change.
    }
  }

  Future<void> _setPlayerVolume(double value) async {
    try {
      if (_item.kind == MediaKind.audio) {
        await _audioPlayer?.setVolume(value);
      } else {
        await _player?.setVolume(value);
      }
    } on PlatformException {
      // Keep playback available if the native player rejects the change.
    }
  }

  void _finishLevelDrag(DragEndDetails details) {
    final start = _levelDragStart;
    if (start == null) return;
    final level = _brightnessDrag ? _brightness : _volume;
    _levelDragStart = null;
    _levelDragStartY = null;
    _showGestureMessage(
      '${_brightnessDrag ? 'Brightness' : 'Volume'} ${(level * 100).round()}%',
    );
  }

  void _cancelLevelDrag() {
    _levelDragStart = null;
    _levelDragStartY = null;
  }

  Future<void> _restoreBrightness() async {
    try {
      await PlayerDeviceControls.restoreBrightness();
    } on PlatformException {
      // The display will retain its system brightness if restoration fails.
    }
  }

  Future<void> _selectSubtitleFile() async {
    try {
      final file = await FilePicker.pickFile(
        type: FileType.custom,
        allowedExtensions: const ['srt', 'vtt'],
      );
      if (file == null) return;
      final bytes = await file.readAsBytes();
      final cues = parseSubtitleCues(utf8.decode(bytes, allowMalformed: true));
      if (cues.isEmpty) {
        throw const FormatException(
          'No valid subtitle cues were found in that file.',
        );
      }
      if (!mounted) return;
      setState(() => _subtitleCues = cues);
      _updateSubtitleCue(_player?.value.position ?? Duration.zero);
      _showGestureMessage('Subtitles loaded');
    } on Object catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }

  void _clearSubtitles() {
    setState(() {
      _subtitleCues = const [];
      _activeSubtitle = null;
    });
  }

  void _updateSubtitleCue(Duration position) {
    final cue = subtitleCueAt(_subtitleCues, position)?.text;
    if (cue == _activeSubtitle || !mounted) return;
    setState(() => _activeSubtitle = cue);
  }

  Future<void> _toggleOrientation() async {
    _landscape = !_landscape;
    await SystemChrome.setPreferredOrientations(
      _landscape
          ? const [
              DeviceOrientation.landscapeLeft,
              DeviceOrientation.landscapeRight,
            ]
          : const [
              DeviceOrientation.portraitUp,
              DeviceOrientation.portraitDown,
              DeviceOrientation.landscapeLeft,
              DeviceOrientation.landscapeRight,
            ],
    );
    if (mounted) setState(() {});
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.inactive) {
      if (_item.kind == MediaKind.video &&
          !_isInPictureInPicture &&
          !_pipTransitionRequested) {
        unawaited(_player?.pause());
      }
      _savePosition();
    } else if (state == AppLifecycleState.resumed && mounted) {
      setState(() {});
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _saveTimer?.cancel();
    _uiTimer?.cancel();
    _gestureMessageTimer?.cancel();
    _audioStateSubscription?.cancel();
    PlayerPictureInPicture.clearModeListener();
    _savePosition();
    _player?.dispose();
    if (_brightnessLoaded) unawaited(_restoreBrightness());
    SystemChrome.setPreferredOrientations(const [
      DeviceOrientation.portraitUp,
      DeviceOrientation.portraitDown,
      DeviceOrientation.landscapeLeft,
      DeviceOrientation.landscapeRight,
    ]);
    SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final player = _player;
    final isAudio = _item.kind == MediaKind.audio;
    return Scaffold(
      backgroundColor: Colors.black,
      body: SafeArea(
        top: false,
        bottom: false,
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: () {
            if (_isInPictureInPicture) {
              _showPictureInPictureControls();
              return;
            }
            if (!_locked) setState(() => _controlsVisible = !_controlsVisible);
          },
          onDoubleTapDown: (details) =>
              _doubleTapPosition = details.localPosition,
          onDoubleTap: _handleDoubleTap,
          onHorizontalDragStart: _beginSeekDrag,
          onHorizontalDragUpdate: _updateSeekDrag,
          onHorizontalDragEnd: _finishSeekDrag,
          onVerticalDragStart: _beginLevelDrag,
          onVerticalDragUpdate: _updateLevelDrag,
          onVerticalDragEnd: _finishLevelDrag,
          onVerticalDragCancel: _cancelLevelDrag,
          child: Stack(
            fit: StackFit.expand,
            children: [
              if (!isAudio && player != null && player.value.isInitialized)
                Center(
                  child: AspectRatio(
                    aspectRatio: player.value.aspectRatio,
                    child: VideoPlayer(player),
                  ),
                )
              else
                Center(
                  child: Icon(
                    isAudio ? Icons.graphic_eq_rounded : Icons.movie_outlined,
                    color: const Color(0xFF76E7B2),
                    size: 90,
                  ),
                ),
              if (_loading)
                const Center(
                  child: CircularProgressIndicator(color: Color(0xFF76E7B2)),
                ),
              if (!_isInPictureInPicture && _error != null) _errorView(_error!),
              if (!_isInPictureInPicture &&
                  _controlsVisible &&
                  !_locked &&
                  !_loading &&
                  _error == null)
                isAudio ? _audioControls() : _controls(player),
              if (_isInPictureInPicture &&
                  _controlsVisible &&
                  !_loading &&
                  _error == null)
                _pictureInPictureControls(player),
              if (!_isInPictureInPicture && _activeSubtitle != null)
                Positioned(
                  left: 20,
                  right: 20,
                  bottom: _controlsVisible ? 145 : 32,
                  child: IgnorePointer(
                    child: DecoratedBox(
                      decoration: BoxDecoration(
                        color: Colors.black.withValues(alpha: 0.72),
                        borderRadius: BorderRadius.circular(8),
                      ),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 12,
                          vertical: 7,
                        ),
                        child: Text(
                          _activeSubtitle!,
                          textAlign: TextAlign.center,
                          style: const TextStyle(
                            color: Colors.white,
                            fontSize: 18,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              if (!_isInPictureInPicture && _dragTarget != null)
                _seekGestureOverlay(),
              if (!_isInPictureInPicture && _gestureMessage != null)
                _gestureMessageOverlay(_gestureMessage!),
              if (!_isInPictureInPicture &&
                  _locked &&
                  !_loading &&
                  _error == null)
                Positioned(
                  right: 22,
                  top: 36,
                  child: IconButton.filledTonal(
                    onPressed: () => setState(() {
                      _locked = false;
                      _controlsVisible = true;
                    }),
                    tooltip: 'Unlock controls',
                    icon: const Icon(Icons.lock_open_rounded),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _seekGestureOverlay() {
    final start = _dragStartPosition ?? Duration.zero;
    final target = _dragTarget ?? start;
    final deltaMs = target.inMilliseconds - start.inMilliseconds;
    final amount = _time(Duration(milliseconds: deltaMs.abs()));
    return IgnorePointer(
      child: Center(
        child: DecoratedBox(
          decoration: BoxDecoration(
            color: Colors.black.withValues(alpha: 0.74),
            borderRadius: BorderRadius.circular(18),
          ),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 22, vertical: 13),
            child: Text(
              '${deltaMs < 0 ? '−' : '+'}$amount',
              style: const TextStyle(
                color: Colors.white,
                fontSize: 20,
                fontWeight: FontWeight.w700,
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _gestureMessageOverlay(String message) => IgnorePointer(
    child: Center(
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: Colors.black.withValues(alpha: 0.74),
          borderRadius: BorderRadius.circular(18),
        ),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 22, vertical: 13),
          child: Text(
            message,
            style: const TextStyle(
              color: Colors.white,
              fontSize: 18,
              fontWeight: FontWeight.w700,
            ),
          ),
        ),
      ),
    ),
  );

  Widget _pictureInPictureControls(VideoPlayerController? player) => ColoredBox(
    color: Colors.black.withValues(alpha: 0.28),
    child: Center(
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          IconButton.filledTonal(
            onPressed: () => _seekRelative(player, -10),
            tooltip: 'Back 10 seconds',
            icon: const Icon(Icons.replay_10_rounded),
          ),
          IconButton.filled(
            onPressed: () => _togglePlayback(player, _isPlaying),
            tooltip: _isPlaying ? 'Pause' : 'Play',
            style: IconButton.styleFrom(
              backgroundColor: const Color(0xFF76E7B2),
              foregroundColor: Colors.black,
            ),
            icon: Icon(
              _isPlaying ? Icons.pause_rounded : Icons.play_arrow_rounded,
            ),
          ),
          IconButton.filledTonal(
            onPressed: () => _seekRelative(player, 10),
            tooltip: 'Forward 10 seconds',
            icon: const Icon(Icons.forward_10_rounded),
          ),
        ],
      ),
    ),
  );

  Widget _audioControls() {
    final player = _audioPlayer;
    if (player == null) return const SizedBox.shrink();
    return StreamBuilder<Duration>(
      stream: player.positionStream,
      initialData: player.position,
      builder: (context, snapshot) {
        final position = _scrubPosition ?? snapshot.data ?? Duration.zero;
        final duration = player.duration ?? Duration.zero;
        final maxMs = duration.inMilliseconds.clamp(1, 1 << 31);
        return ColoredBox(
          color: Colors.black.withValues(alpha: 0.36),
          child: Column(
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(10, 20, 10, 8),
                child: Row(
                  children: [
                    IconButton(
                      onPressed: () => Navigator.of(context).pop(),
                      color: Colors.white,
                      icon: const Icon(Icons.close_rounded),
                    ),
                    Expanded(
                      child: Text(
                        _item.name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          color: Colors.white,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                    IconButton(
                      tooltip: _locked ? 'Unlock controls' : 'Lock controls',
                      onPressed: () => setState(() {
                        _locked = !_locked;
                        _controlsVisible = !_locked;
                      }),
                      color: Colors.white,
                      icon: Icon(
                        _locked
                            ? Icons.lock_open_rounded
                            : Icons.lock_outline_rounded,
                      ),
                    ),
                    IconButton(
                      tooltip: _landscape ? 'Allow rotation' : 'Rotate screen',
                      onPressed: _toggleOrientation,
                      color: Colors.white,
                      icon: const Icon(Icons.screen_rotation_rounded),
                    ),
                  ],
                ),
              ),
              const Spacer(),
              Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  IconButton(
                    onPressed: () => _step(-1),
                    color: Colors.white,
                    iconSize: 34,
                    icon: const Icon(Icons.skip_previous_rounded),
                  ),
                  const SizedBox(width: 26),
                  IconButton.filled(
                    onPressed: _toggleAudioPlayback,
                    iconSize: 36,
                    style: IconButton.styleFrom(
                      backgroundColor: const Color(0xFF76E7B2),
                      foregroundColor: Colors.black,
                    ),
                    icon: Icon(
                      player.playing
                          ? Icons.pause_rounded
                          : Icons.play_arrow_rounded,
                    ),
                  ),
                  const SizedBox(width: 26),
                  IconButton(
                    onPressed: () => _step(1),
                    color: Colors.white,
                    iconSize: 34,
                    icon: const Icon(Icons.skip_next_rounded),
                  ),
                ],
              ),
              const Spacer(),
              Padding(
                padding: const EdgeInsets.fromLTRB(22, 0, 22, 14),
                child: Column(
                  children: [
                    Slider(
                      min: 0,
                      max: maxMs.toDouble(),
                      value: position.inMilliseconds.clamp(0, maxMs).toDouble(),
                      onChanged: duration <= Duration.zero
                          ? null
                          : (ms) => setState(
                              () => _scrubPosition = Duration(
                                milliseconds: ms.round(),
                              ),
                            ),
                      onChangeEnd: (ms) async {
                        await player.seek(Duration(milliseconds: ms.round()));
                        if (mounted) setState(() => _scrubPosition = null);
                      },
                    ),
                    Row(
                      children: [
                        Text(
                          _time(position),
                          style: const TextStyle(color: Colors.white70),
                        ),
                        const Spacer(),
                        PopupMenuButton<double>(
                          tooltip: 'Playback speed',
                          initialValue: _speed,
                          onSelected: (speed) async {
                            setState(() => _speed = speed);
                            await player.setSpeed(speed);
                          },
                          itemBuilder: (context) =>
                              const <double>[0.5, 0.75, 1.0, 1.25, 1.5, 2.0]
                                  .map(
                                    (speed) => PopupMenuItem(
                                      value: speed,
                                      child: Text('${speed}×'),
                                    ),
                                  )
                                  .toList(),
                          child: Padding(
                            padding: const EdgeInsets.all(8),
                            child: Text(
                              '${_speed}×',
                              style: const TextStyle(color: Colors.white),
                            ),
                          ),
                        ),
                        const Spacer(),
                        Text(
                          _time(duration),
                          style: const TextStyle(color: Colors.white70),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _controls(VideoPlayerController? player) {
    final value = player?.value;
    final position = _scrubPosition ?? value?.position ?? Duration.zero;
    final duration = value?.duration ?? Duration.zero;
    final maxMs = duration.inMilliseconds.clamp(1, 1 << 31);
    return ColoredBox(
      color: Colors.black.withValues(alpha: 0.36),
      child: Column(
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(10, 20, 10, 8),
            child: Row(
              children: [
                IconButton(
                  onPressed: () => Navigator.of(context).pop(),
                  color: Colors.white,
                  icon: const Icon(Icons.close_rounded),
                ),
                Expanded(
                  child: Text(
                    _item.name,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      color: Colors.white,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
                if (isVideo(_item))
                  IconButton(
                    tooltip: 'Audio tracks',
                    onPressed: _selectAudioTrack,
                    color: Colors.white,
                    icon: const Icon(Icons.audiotrack_rounded),
                  ),
                if (isVideo(_item))
                  PopupMenuButton<String>(
                    tooltip: 'Subtitles',
                    icon: const Icon(Icons.subtitles_outlined),
                    color: const Color(0xFF202627),
                    onSelected: (action) {
                      if (action == 'load') unawaited(_selectSubtitleFile());
                      if (action == 'off') _clearSubtitles();
                    },
                    itemBuilder: (_) => [
                      const PopupMenuItem(
                        value: 'load',
                        child: Text('Load SRT or VTT file'),
                      ),
                      if (_subtitleCues.isNotEmpty)
                        const PopupMenuItem(
                          value: 'off',
                          child: Text('Turn subtitles off'),
                        ),
                    ],
                  ),
                if (Platform.isAndroid && isVideo(_item))
                  IconButton(
                    tooltip: 'Picture-in-picture',
                    onPressed: _enterPictureInPicture,
                    color: Colors.white,
                    icon: const Icon(Icons.picture_in_picture_alt_rounded),
                  ),
                IconButton(
                  tooltip: 'Lock controls',
                  onPressed: () => setState(() {
                    _locked = true;
                    _controlsVisible = false;
                  }),
                  color: Colors.white,
                  icon: const Icon(Icons.lock_outline_rounded),
                ),
                IconButton(
                  tooltip: _landscape ? 'Allow rotation' : 'Rotate screen',
                  onPressed: _toggleOrientation,
                  color: Colors.white,
                  icon: const Icon(Icons.screen_rotation_rounded),
                ),
              ],
            ),
          ),
          const Spacer(),
          if (isVideo(_item))
            Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                IconButton(
                  onPressed: () => _seekRelative(player, -10),
                  color: Colors.white,
                  iconSize: 34,
                  icon: const Icon(Icons.replay_10_rounded),
                ),
                const SizedBox(width: 34),
                IconButton.filled(
                  onPressed: value == null
                      ? null
                      : () => _togglePlayback(player, value.isPlaying),
                  iconSize: 34,
                  style: IconButton.styleFrom(
                    backgroundColor: const Color(0xFF76E7B2),
                    foregroundColor: Colors.black,
                  ),
                  icon: Icon(
                    value?.isPlaying == true
                        ? Icons.pause_rounded
                        : Icons.play_arrow_rounded,
                  ),
                ),
                const SizedBox(width: 34),
                IconButton(
                  onPressed: () => _seekRelative(player, 10),
                  color: Colors.white,
                  iconSize: 34,
                  icon: const Icon(Icons.forward_10_rounded),
                ),
              ],
            )
          else
            Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                IconButton(
                  onPressed: () => _step(-1),
                  color: Colors.white,
                  iconSize: 34,
                  icon: const Icon(Icons.skip_previous_rounded),
                ),
                IconButton.filled(
                  onPressed: value == null
                      ? null
                      : () => _togglePlayback(player, value.isPlaying),
                  iconSize: 34,
                  style: IconButton.styleFrom(
                    backgroundColor: const Color(0xFF76E7B2),
                    foregroundColor: Colors.black,
                  ),
                  icon: Icon(
                    value?.isPlaying == true
                        ? Icons.pause_rounded
                        : Icons.play_arrow_rounded,
                  ),
                ),
                IconButton(
                  onPressed: () => _step(1),
                  color: Colors.white,
                  iconSize: 34,
                  icon: const Icon(Icons.skip_next_rounded),
                ),
              ],
            ),
          const Spacer(),
          if (value != null)
            Padding(
              padding: const EdgeInsets.fromLTRB(22, 0, 22, 14),
              child: Column(
                children: [
                  Slider(
                    min: 0,
                    max: maxMs.toDouble(),
                    value: position.inMilliseconds.clamp(0, maxMs).toDouble(),
                    onChanged: (ms) => setState(
                      () => _scrubPosition = Duration(milliseconds: ms.round()),
                    ),
                    onChangeEnd: (ms) async {
                      await player?.seekTo(Duration(milliseconds: ms.round()));
                      _updateSubtitleCue(Duration(milliseconds: ms.round()));
                      if (mounted) setState(() => _scrubPosition = null);
                    },
                  ),
                  Row(
                    children: [
                      Text(
                        _time(position),
                        style: const TextStyle(color: Colors.white70),
                      ),
                      const Spacer(),
                      PopupMenuButton<double>(
                        tooltip: 'Playback speed',
                        initialValue: _speed,
                        onSelected: (speed) async {
                          setState(() => _speed = speed);
                          await player?.setPlaybackSpeed(speed);
                        },
                        itemBuilder: (context) =>
                            const <double>[0.5, 0.75, 1.0, 1.25, 1.5, 2.0]
                                .map(
                                  (speed) => PopupMenuItem(
                                    value: speed,
                                    child: Text('${speed}×'),
                                  ),
                                )
                                .toList(),
                        child: Padding(
                          padding: const EdgeInsets.all(8),
                          child: Text(
                            '${_speed}×',
                            style: const TextStyle(color: Colors.white),
                          ),
                        ),
                      ),
                      const Spacer(),
                      Text(
                        _time(duration),
                        style: const TextStyle(color: Colors.white70),
                      ),
                    ],
                  ),
                ],
              ),
            ),
        ],
      ),
    );
  }

  Widget _errorView(String message) => Center(
    child: Padding(
      padding: const EdgeInsets.all(32),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          const Icon(
            Icons.error_outline_rounded,
            color: Color(0xFF76E7B2),
            size: 44,
          ),
          const SizedBox(height: 14),
          const Text(
            'Playback failed',
            style: TextStyle(
              color: Colors.white,
              fontSize: 20,
              fontWeight: FontWeight.bold,
            ),
          ),
          const SizedBox(height: 8),
          Text(
            message,
            textAlign: TextAlign.center,
            style: const TextStyle(color: Colors.white70),
          ),
          const SizedBox(height: 18),
          FilledButton.tonal(
            onPressed: _loadItem,
            child: const Text('Try again'),
          ),
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: const Text('Close'),
          ),
        ],
      ),
    ),
  );

  bool isVideo(MediaItem item) => item.kind == MediaKind.video;

  Future<void> _seekRelative(VideoPlayerController? player, int seconds) async {
    if (player == null || !player.value.isInitialized) return;
    final target = player.value.position + Duration(seconds: seconds);
    final clamped = target < Duration.zero
        ? Duration.zero
        : target > player.value.duration
        ? player.value.duration
        : target;
    await player.seekTo(clamped);
    _updateSubtitleCue(clamped);
  }

  Future<void> _togglePlayback(
    VideoPlayerController? player,
    bool isPlaying,
  ) async {
    if (isPlaying) {
      await player?.pause();
    } else {
      await player?.play();
    }
    if (mounted) setState(() {});
  }

  Future<void> _toggleAudioPlayback() async {
    final player = _audioPlayer;
    if (player == null) return;
    if (player.playing) {
      await player.pause();
    } else {
      _startAudio(player);
    }
  }

  void _startAudio(ja.AudioPlayer player) {
    unawaited(
      player.play().catchError((Object error, StackTrace stackTrace) {
        if (mounted) {
          setState(() {
            _error = 'Audio playback stopped unexpectedly.\n$error';
          });
        }
      }),
    );
  }

  Future<void> _seekTo(Duration position) async {
    if (_item.kind == MediaKind.audio) {
      await _audioPlayer?.seek(position);
    } else {
      await _player?.seekTo(position);
    }
  }

  String _time(Duration duration) {
    final hours = duration.inHours;
    final minutes = duration.inMinutes.remainder(60).toString().padLeft(2, '0');
    final seconds = duration.inSeconds.remainder(60).toString().padLeft(2, '0');
    return hours > 0 ? '$hours:$minutes:$seconds' : '$minutes:$seconds';
  }
}
