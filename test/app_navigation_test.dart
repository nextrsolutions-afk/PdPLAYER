import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/app.dart';
import 'package:pd_player/services/library_controller.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('opens Home, Files, and Settings sections', (tester) async {
    SharedPreferences.setMockInitialValues({});
    final preferences = await SharedPreferences.getInstance();
    final tempDirectory = Directory.systemTemp.createTempSync(
      'pd_player_widget_test_',
    );
    final library = LibraryController.forTesting(
      dataDirectory: tempDirectory,
      preferences: preferences,
    );
    addTearDown(() {
      library.dispose();
      tempDirectory.deleteSync(recursive: true);
    });

    await tester.pumpWidget(PdPlayerApp(library: library));
    await tester.pump(const Duration(milliseconds: 350));
    expect(find.text('PD PLAYER'), findsOneWidget);
    expect(find.text('Add media to your library'), findsOneWidget);

    await tester.tap(find.text('Files'));
    await tester.pump(const Duration(milliseconds: 350));
    expect(find.text('File manager'), findsOneWidget);

    await tester.tap(find.text('Settings'));
    await tester.pump(const Duration(milliseconds: 350));
    expect(find.text('Your library stays in the app'), findsOneWidget);
  });
}
