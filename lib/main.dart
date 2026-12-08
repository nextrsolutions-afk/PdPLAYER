import 'package:flutter/widgets.dart';

import 'app.dart';
import 'services/background_audio_playback.dart';
import 'services/library_controller.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await BackgroundAudioPlayback.initialize();
  final library = await LibraryController.create();
  runApp(PdPlayerApp(library: library));
}
