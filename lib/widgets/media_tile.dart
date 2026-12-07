import 'package:material_ui/material_ui.dart';

import '../models/media_item.dart';

class MediaTile extends StatelessWidget {
  const MediaTile({
    required this.item,
    required this.onTap,
    required this.onFavorite,
    this.onLongPress,
    this.onMenu,
    this.selected = false,
    this.selectionMode = false,
    super.key,
  });

  final MediaItem item;
  final VoidCallback onTap;
  final VoidCallback onFavorite;
  final VoidCallback? onLongPress;
  final ValueChanged<String>? onMenu;
  final bool selected;
  final bool selectionMode;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 3),
      onTap: onTap,
      onLongPress: onLongPress,
      leading: selectionMode
          ? Checkbox(value: selected, onChanged: (_) => onTap())
          : Container(
              width: 48,
              height: 48,
              decoration: BoxDecoration(
                color: colors.primary.withValues(alpha: 0.13),
                borderRadius: BorderRadius.circular(15),
              ),
              child: Icon(
                item.kind == MediaKind.video
                    ? Icons.play_arrow_rounded
                    : Icons.graphic_eq_rounded,
                color: colors.primary,
                size: 25,
              ),
            ),
      title: Text(item.name, maxLines: 1, overflow: TextOverflow.ellipsis),
      subtitle: Text(
        '${item.kind == MediaKind.video ? 'Video' : 'Audio'}  ·  ${formatBytes(item.sizeBytes)}',
      ),
      trailing: selectionMode
          ? null
          : Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                IconButton(
                  tooltip: item.favorite
                      ? 'Remove from favorites'
                      : 'Add to favorites',
                  onPressed: onFavorite,
                  icon: Icon(
                    item.favorite
                        ? Icons.favorite_rounded
                        : Icons.favorite_border_rounded,
                  ),
                  color: item.favorite
                      ? colors.primary
                      : colors.onSurfaceVariant,
                ),
                if (onMenu != null)
                  PopupMenuButton<String>(
                    tooltip: 'File actions',
                    onSelected: onMenu,
                    itemBuilder: (context) => const [
                      PopupMenuItem(value: 'details', child: Text('Details')),
                      PopupMenuItem(value: 'rename', child: Text('Rename')),
                      PopupMenuItem(
                        value: 'duplicate',
                        child: Text('Make a copy'),
                      ),
                      PopupMenuItem(
                        value: 'move',
                        child: Text('Move to folder'),
                      ),
                      PopupMenuItem(value: 'delete', child: Text('Delete')),
                    ],
                  ),
              ],
            ),
    );
  }
}
