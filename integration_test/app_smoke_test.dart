import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';
import 'package:pd_player/app.dart';
import 'package:pd_player/services/library_controller.dart';

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('opens the local library home screen', (tester) async {
    final library = await LibraryController.create();
    await tester.pumpWidget(PdPlayerApp(library: library));
    await tester.pumpAndSettle();

    expect(find.text('PD PLAYER'), findsOneWidget);
    expect(find.text('Add media to your library'), findsOneWidget);
  });
}
