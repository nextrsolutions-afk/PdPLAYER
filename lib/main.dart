import 'package:flutter/widgets.dart';

import 'app.dart';
import 'services/library_controller.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  final library = await LibraryController.create();
  runApp(PdPlayerApp(library: library));
}
