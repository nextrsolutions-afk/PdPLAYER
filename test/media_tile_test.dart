import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pd_player/models/media_item.dart';
import 'package:pd_player/widgets/media_tile.dart';

void main() {
  testWidgets('shows file details and calls favorite action', (tester) async {
    var favoriteTaps = 0;
    final item = MediaItem(
      id: 'item-1',
      name: 'sample.mp4',
      storedName: 'sample-internal.mp4',
      kind: MediaKind.video,
      sizeBytes: 1024,
    );

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: MediaTile(
            item: item,
            onTap: () {},
            onFavorite: () => favoriteTaps++,
          ),
        ),
      ),
    );

    expect(find.text('sample.mp4'), findsOneWidget);
    expect(find.text('Video  ·  1.0 KB'), findsOneWidget);
    await tester.tap(find.byTooltip('Add to favorites'));
    expect(favoriteTaps, 1);
  });
}
