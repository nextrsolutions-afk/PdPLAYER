import 'package:file_picker/file_picker.dart';
import 'package:material_ui/material_ui.dart';

import '../models/media_item.dart';
import '../services/external_media_picker.dart';
import '../services/library_controller.dart';
import '../widgets/media_tile.dart';
import 'player_screen.dart';

enum _MediaImportSource { files, folder }

class LibraryShell extends StatefulWidget {
  const LibraryShell({required this.library, super.key});

  final LibraryController library;

  @override
  State<LibraryShell> createState() => _LibraryShellState();
}

class _LibraryShellState extends State<LibraryShell> {
  int _index = 0;
  final ExternalMediaPicker _externalMediaPicker = const ExternalMediaPicker();

  Future<void> _importMedia() async {
    var progressShown = false;
    List<StagedMediaFile>? stagedFiles;
    try {
      final source = await showModalBottomSheet<_MediaImportSource>(
        context: context,
        builder: (context) => SafeArea(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              ListTile(
                leading: const Icon(Icons.audio_file_outlined),
                title: const Text('Choose media files'),
                subtitle: const Text('Pick individual audio or video files.'),
                onTap: () =>
                    Navigator.of(context).pop(_MediaImportSource.files),
              ),
              ListTile(
                leading: const Icon(Icons.folder_open_outlined),
                title: const Text('Import a folder'),
                subtitle: const Text(
                  'Copy supported media from a folder and its subfolders.',
                ),
                onTap: () =>
                    Navigator.of(context).pop(_MediaImportSource.folder),
              ),
              const SizedBox(height: 8),
            ],
          ),
        ),
      );
      if (!mounted || source == null) return;

      var totalFiles = 0;
      late List<ImportIssue> issues;
      if (source == _MediaImportSource.files) {
        final files = await FilePicker.pickFiles(
          type: FileType.custom,
          allowedExtensions: mediaExtensions.toList(),
        );
        if (!mounted || files.isEmpty) return;
        totalFiles = files.length;
        showDialog<void>(
          context: context,
          barrierDismissible: false,
          builder: (_) => _importProgressDialog(),
        );
        progressShown = true;
        issues = await widget.library.importFiles(files);
      } else {
        stagedFiles = await _externalMediaPicker.pickAndStageMedia();
        if (!mounted || stagedFiles == null) return;
        if (stagedFiles.isEmpty) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text('No supported media files were found.'),
            ),
          );
          return;
        }
        totalFiles = stagedFiles.length;
        showDialog<void>(
          context: context,
          barrierDismissible: false,
          builder: (_) => _importProgressDialog(),
        );
        progressShown = true;
        issues = await widget.library.importStagedFiles(stagedFiles);
      }

      if (!mounted) return;
      Navigator.of(context).pop();
      progressShown = false;
      final importedCount = totalFiles - issues.length;
      final messenger = ScaffoldMessenger.of(context);
      messenger.showSnackBar(
        SnackBar(
          content: Text(
            issues.isEmpty
                ? 'Added $importedCount file${importedCount == 1 ? '' : 's'} to your library.'
                : 'Some files could not be imported: ${issues.map((issue) => issue.fileName).join(', ')}',
          ),
          duration: const Duration(seconds: 4),
        ),
      );
    } on Object catch (error) {
      if (!mounted) return;
      if (progressShown && Navigator.of(context).canPop())
        Navigator.of(context).pop();
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text('Could not import media: $error')));
    } finally {
      if (stagedFiles != null) await _externalMediaPicker.cleanup(stagedFiles);
    }
  }

  AlertDialog _importProgressDialog() => const AlertDialog(
    content: Row(
      children: [
        SizedBox(
          width: 22,
          height: 22,
          child: CircularProgressIndicator(strokeWidth: 2.5),
        ),
        SizedBox(width: 18),
        Expanded(child: Text('Copying media into your library…')),
      ],
    ),
  );

  void _openPlayer(List<MediaItem> queue, int index) {
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => PlayerScreen(
          library: widget.library,
          queue: queue,
          startIndex: index,
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final destinations = const [
      NavigationDestination(
        icon: Icon(Icons.home_outlined),
        selectedIcon: Icon(Icons.home_rounded),
        label: 'Home',
      ),
      NavigationDestination(
        icon: Icon(Icons.movie_outlined),
        selectedIcon: Icon(Icons.movie_rounded),
        label: 'Videos',
      ),
      NavigationDestination(
        icon: Icon(Icons.music_note_outlined),
        selectedIcon: Icon(Icons.music_note_rounded),
        label: 'Music',
      ),
      NavigationDestination(
        icon: Icon(Icons.folder_open_outlined),
        selectedIcon: Icon(Icons.folder_open_rounded),
        label: 'Files',
      ),
      NavigationDestination(
        icon: Icon(Icons.tune_rounded),
        selectedIcon: Icon(Icons.tune_rounded),
        label: 'Settings',
      ),
    ];
    final pages = [
      HomeScreen(
        library: widget.library,
        onImport: _importMedia,
        onOpen: _openPlayer,
      ),
      MediaCategoryScreen(
        library: widget.library,
        kind: MediaKind.video,
        onImport: _importMedia,
        onOpen: _openPlayer,
      ),
      MediaCategoryScreen(
        library: widget.library,
        kind: MediaKind.audio,
        onImport: _importMedia,
        onOpen: _openPlayer,
      ),
      FileManagerScreen(
        library: widget.library,
        onImport: _importMedia,
        onOpen: _openPlayer,
      ),
      SettingsScreen(library: widget.library),
    ];
    return LayoutBuilder(
      builder: (context, constraints) {
        if (constraints.maxWidth >= 840) {
          return Scaffold(
            body: Row(
              children: [
                NavigationRail(
                  selectedIndex: _index,
                  onDestinationSelected: (value) =>
                      setState(() => _index = value),
                  labelType: NavigationRailLabelType.all,
                  destinations: const [
                    NavigationRailDestination(
                      icon: Icon(Icons.home_outlined),
                      selectedIcon: Icon(Icons.home_rounded),
                      label: Text('Home'),
                    ),
                    NavigationRailDestination(
                      icon: Icon(Icons.movie_outlined),
                      selectedIcon: Icon(Icons.movie_rounded),
                      label: Text('Videos'),
                    ),
                    NavigationRailDestination(
                      icon: Icon(Icons.music_note_outlined),
                      selectedIcon: Icon(Icons.music_note_rounded),
                      label: Text('Music'),
                    ),
                    NavigationRailDestination(
                      icon: Icon(Icons.folder_open_outlined),
                      selectedIcon: Icon(Icons.folder_open_rounded),
                      label: Text('Files'),
                    ),
                    NavigationRailDestination(
                      icon: Icon(Icons.tune_rounded),
                      selectedIcon: Icon(Icons.tune_rounded),
                      label: Text('Settings'),
                    ),
                  ],
                ),
                const VerticalDivider(width: 1),
                Expanded(
                  child: IndexedStack(index: _index, children: pages),
                ),
              ],
            ),
          );
        }
        return Scaffold(
          body: IndexedStack(index: _index, children: pages),
          bottomNavigationBar: NavigationBar(
            selectedIndex: _index,
            onDestinationSelected: (value) => setState(() => _index = value),
            destinations: destinations,
          ),
        );
      },
    );
  }
}

class HomeScreen extends StatelessWidget {
  const HomeScreen({
    required this.library,
    required this.onImport,
    required this.onOpen,
    super.key,
  });

  final LibraryController library;
  final Future<void> Function() onImport;
  final void Function(List<MediaItem>, int) onOpen;

  @override
  Widget build(BuildContext context) {
    final recent = library.recentlyPlayed.take(4).toList();
    final added = library.recentlyAdded.take(5).toList();
    return Scaffold(
      appBar: AppBar(
        title: const _BrandTitle(),
        actions: [
          IconButton(
            tooltip: 'Add media',
            onPressed: onImport,
            icon: const Icon(Icons.add_rounded),
          ),
          const SizedBox(width: 8),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(18, 10, 18, 32),
        children: [
          Text(
            'Your media, in one place.',
            style: Theme.of(context).textTheme.headlineMedium?.copyWith(
              fontWeight: FontWeight.w800,
              letterSpacing: -0.8,
            ),
          ),
          const SizedBox(height: 8),
          Text(
            'A private library that stays on this device.',
            style: Theme.of(context).textTheme.bodyLarge?.copyWith(
              color: Theme.of(context).colorScheme.onSurfaceVariant,
            ),
          ),
          const SizedBox(height: 22),
          _ImportCard(onImport: onImport),
          if (recent.isNotEmpty) ...[
            const SizedBox(height: 28),
            const _SectionHeading(
              title: 'Pick up where you left off',
              action: null,
              onPressed: null,
            ),
            const SizedBox(height: 10),
            ...recent.map(
              (item) => MediaTile(
                item: item,
                onTap: () => onOpen(recent, recent.indexOf(item)),
                onFavorite: () => library.toggleFavorite(item.id),
              ),
            ),
          ],
          if (added.isNotEmpty) ...[
            const SizedBox(height: 25),
            _SectionHeading(
              title: 'Recently added',
              action: null,
              onPressed: null,
            ),
            const SizedBox(height: 10),
            ...added.map(
              (item) => MediaTile(
                item: item,
                onTap: () => onOpen(added, added.indexOf(item)),
                onFavorite: () => library.toggleFavorite(item.id),
              ),
            ),
          ],
          if (library.items.isEmpty) ...[
            const SizedBox(height: 28),
            const _EmptyState(
              icon: Icons.video_library_outlined,
              title: 'Your library is ready',
              message:
                  'Add music or video files from Files. PD PLAYER will keep a private copy in its local library.',
            ),
          ],
        ],
      ),
    );
  }
}

class MediaCategoryScreen extends StatefulWidget {
  const MediaCategoryScreen({
    required this.library,
    required this.kind,
    required this.onImport,
    required this.onOpen,
    super.key,
  });

  final LibraryController library;
  final MediaKind kind;
  final Future<void> Function() onImport;
  final void Function(List<MediaItem>, int) onOpen;

  @override
  State<MediaCategoryScreen> createState() => _MediaCategoryScreenState();
}

class _MediaCategoryScreenState extends State<MediaCategoryScreen> {
  String _query = '';
  bool _searching = false;
  _MediaSort _sort = _MediaSort.name;

  @override
  Widget build(BuildContext context) {
    final title = widget.kind == MediaKind.video ? 'Videos' : 'Music';
    final items = widget.library
        .itemsFor(kind: widget.kind)
        .where((item) => item.name.toLowerCase().contains(_query.toLowerCase()))
        .toList();
    switch (_sort) {
      case _MediaSort.name:
        items.sort(
          (a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()),
        );
        break;
      case _MediaSort.size:
        items.sort((a, b) => b.sizeBytes.compareTo(a.sizeBytes));
        break;
      case _MediaSort.added:
        items.sort(
          (a, b) =>
              (b.addedAt ?? DateTime(0)).compareTo(a.addedAt ?? DateTime(0)),
        );
        break;
    }
    return Scaffold(
      appBar: AppBar(
        title: _searching
            ? TextField(
                autofocus: true,
                decoration: const InputDecoration(
                  hintText: 'Search this library',
                  border: InputBorder.none,
                ),
                onChanged: (value) => setState(() => _query = value),
              )
            : Text(title),
        actions: [
          IconButton(
            tooltip: _searching ? 'Close search' : 'Search',
            onPressed: () => setState(() {
              _searching = !_searching;
              _query = '';
            }),
            icon: Icon(_searching ? Icons.close_rounded : Icons.search_rounded),
          ),
          PopupMenuButton<_MediaSort>(
            tooltip: 'Sort files',
            onSelected: (value) => setState(() => _sort = value),
            itemBuilder: (_) => const [
              PopupMenuItem(value: _MediaSort.name, child: Text('Name')),
              PopupMenuItem(
                value: _MediaSort.added,
                child: Text('Recently added'),
              ),
              PopupMenuItem(
                value: _MediaSort.size,
                child: Text('Largest first'),
              ),
            ],
          ),
          IconButton(
            tooltip: 'Add media',
            onPressed: widget.onImport,
            icon: const Icon(Icons.add_rounded),
          ),
          const SizedBox(width: 8),
        ],
      ),
      body: items.isEmpty
          ? _EmptyState(
              icon: widget.kind == MediaKind.video
                  ? Icons.movie_outlined
                  : Icons.music_note_outlined,
              title: _query.isEmpty ? 'No $title yet' : 'No matches',
              message: _query.isEmpty
                  ? 'Add files to your local library to see them here.'
                  : 'Try another name.',
              action: _query.isEmpty ? 'Add media' : null,
              onAction: _query.isEmpty ? widget.onImport : null,
            )
          : ListView.separated(
              padding: const EdgeInsets.symmetric(vertical: 8),
              itemCount: items.length,
              separatorBuilder: (_, __) => const Divider(height: 1, indent: 80),
              itemBuilder: (context, index) => MediaTile(
                item: items[index],
                onTap: () => widget.onOpen(items, index),
                onFavorite: () =>
                    widget.library.toggleFavorite(items[index].id),
              ),
            ),
    );
  }
}

enum _FileView { all, folders, recent, favorites }

enum _MediaSort { name, added, size }

class FileManagerScreen extends StatefulWidget {
  const FileManagerScreen({
    required this.library,
    required this.onImport,
    required this.onOpen,
    super.key,
  });

  final LibraryController library;
  final Future<void> Function() onImport;
  final void Function(List<MediaItem>, int) onOpen;

  @override
  State<FileManagerScreen> createState() => _FileManagerScreenState();
}

class _FileManagerScreenState extends State<FileManagerScreen> {
  _FileView _view = _FileView.all;
  _MediaSort _sort = _MediaSort.name;
  String? _folderId;
  String _query = '';
  bool _searching = false;
  final Set<String> _selected = {};

  @override
  Widget build(BuildContext context) {
    final heading = _selected.isNotEmpty
        ? '${_selected.length} selected'
        : 'File manager';
    final activeFolderId = _view == _FileView.folders
        ? (_folderId ?? rootFolderId)
        : _folderId;
    final folderMatches = activeFolderId == null
        ? const <LibraryFolder>[]
        : widget.library.folders
              .where((folder) => folder.id == activeFolderId)
              .toList();
    final folder = folderMatches.isEmpty ? null : folderMatches.first;
    final visible = _items()
        .where((item) => item.name.toLowerCase().contains(_query.toLowerCase()))
        .toList();
    _sortItems(visible);
    final foldersMode = _view == _FileView.folders;

    return Scaffold(
      appBar: AppBar(
        leading: _folderId != null
            ? IconButton(
                tooltip: 'Back to folders',
                onPressed: _goBackFolder,
                icon: const Icon(Icons.arrow_back_rounded),
              )
            : _selected.isNotEmpty
            ? IconButton(
                tooltip: 'Cancel selection',
                onPressed: () => setState(_selected.clear),
                icon: const Icon(Icons.close_rounded),
              )
            : null,
        title: _searching
            ? TextField(
                autofocus: true,
                decoration: const InputDecoration(
                  hintText: 'Search files',
                  border: InputBorder.none,
                ),
                onChanged: (value) => setState(() => _query = value),
              )
            : Text(folder?.name ?? heading),
        actions: [
          if (_selected.isNotEmpty) ...[
            IconButton(
              tooltip: 'Move selected',
              onPressed: _moveSelected,
              icon: const Icon(Icons.drive_file_move),
            ),
            IconButton(
              tooltip: 'Delete selected',
              onPressed: _deleteSelected,
              icon: const Icon(Icons.delete_outline_rounded),
            ),
          ] else ...[
            IconButton(
              tooltip: _searching ? 'Close search' : 'Search',
              onPressed: () => setState(() {
                _searching = !_searching;
                _query = '';
              }),
              icon: Icon(
                _searching ? Icons.close_rounded : Icons.search_rounded,
              ),
            ),
            if (foldersMode)
              IconButton(
                tooltip: 'New folder',
                onPressed: _createFolder,
                icon: const Icon(Icons.create_new_folder_outlined),
              ),
            PopupMenuButton<_MediaSort>(
              tooltip: 'Sort files',
              onSelected: (value) => setState(() => _sort = value),
              itemBuilder: (_) => const [
                PopupMenuItem(value: _MediaSort.name, child: Text('Name')),
                PopupMenuItem(
                  value: _MediaSort.added,
                  child: Text('Recently added'),
                ),
                PopupMenuItem(
                  value: _MediaSort.size,
                  child: Text('Largest first'),
                ),
              ],
            ),
            IconButton(
              tooltip: 'Add media',
              onPressed: widget.onImport,
              icon: const Icon(Icons.add_rounded),
            ),
            const SizedBox(width: 8),
          ],
        ],
      ),
      body: Column(
        children: [
          if (_folderId == null && !_searching)
            SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.fromLTRB(16, 4, 16, 12),
              child: SegmentedButton<_FileView>(
                segments: const [
                  ButtonSegment(value: _FileView.all, label: Text('All files')),
                  ButtonSegment(
                    value: _FileView.folders,
                    label: Text('Folders'),
                  ),
                  ButtonSegment(value: _FileView.recent, label: Text('Recent')),
                  ButtonSegment(
                    value: _FileView.favorites,
                    label: Text('Favorites'),
                  ),
                ],
                selected: {_view},
                showSelectedIcon: false,
                onSelectionChanged: (selection) => setState(() {
                  _view = selection.first;
                  _folderId = selection.first == _FileView.folders
                      ? rootFolderId
                      : null;
                  _selected.clear();
                }),
              ),
            ),
          if (foldersMode)
            Expanded(
              child: _folderList(visible, activeFolderId ?? rootFolderId),
            )
          else if (visible.isEmpty)
            Expanded(
              child: _EmptyState(
                icon: _view == _FileView.favorites
                    ? Icons.favorite_border_rounded
                    : Icons.folder_open_outlined,
                title: widget.library.items.isEmpty
                    ? 'No imported files yet'
                    : 'Nothing here yet',
                message: widget.library.items.isEmpty
                    ? 'Add media to make a local library. Imported files stay inside this app.'
                    : 'Add a file or choose another section.',
                action: widget.library.items.isEmpty ? 'Add media' : null,
                onAction: widget.library.items.isEmpty ? widget.onImport : null,
              ),
            )
          else
            Expanded(
              child: ListView.separated(
                padding: const EdgeInsets.symmetric(vertical: 4),
                itemCount: visible.length,
                separatorBuilder: (_, __) =>
                    const Divider(height: 1, indent: 80),
                itemBuilder: (context, index) {
                  final item = visible[index];
                  final isSelected = _selected.contains(item.id);
                  return MediaTile(
                    item: item,
                    selected: isSelected,
                    selectionMode: _selected.isNotEmpty,
                    onLongPress: () => setState(() => _selected.add(item.id)),
                    onTap: () {
                      if (_selected.isNotEmpty) {
                        setState(
                          () => isSelected
                              ? _selected.remove(item.id)
                              : _selected.add(item.id),
                        );
                      } else {
                        widget.onOpen(visible, index);
                      }
                    },
                    onFavorite: () => widget.library.toggleFavorite(item.id),
                    onMenu: (action) => _itemAction(item, action),
                  );
                },
              ),
            ),
        ],
      ),
    );
  }

  List<MediaItem> _items() {
    if (_view == _FileView.folders) {
      return widget.library.itemsFor(folderId: _folderId ?? rootFolderId);
    }
    if (_folderId != null) return widget.library.itemsFor(folderId: _folderId);
    switch (_view) {
      case _FileView.recent:
        return widget.library.recentlyPlayed;
      case _FileView.favorites:
        return widget.library.itemsFor(favoritesOnly: true);
      case _FileView.all:
      case _FileView.folders:
        return widget.library.itemsFor();
    }
  }

  void _sortItems(List<MediaItem> items) {
    switch (_sort) {
      case _MediaSort.name:
        items.sort(
          (a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()),
        );
        break;
      case _MediaSort.added:
        items.sort(
          (a, b) =>
              (b.addedAt ?? DateTime(0)).compareTo(a.addedAt ?? DateTime(0)),
        );
        break;
      case _MediaSort.size:
        items.sort((a, b) => b.sizeBytes.compareTo(a.sizeBytes));
        break;
    }
  }

  Widget _folderList(List<MediaItem> visibleItems, String parentId) {
    final folders = widget.library.childFolders(parentId);
    if (folders.isEmpty && visibleItems.isEmpty)
      return const _EmptyState(
        icon: Icons.folder_open_rounded,
        title: 'This folder is empty',
        message: 'Add media or create a folder to organize your library.',
      );
    return ListView.separated(
      padding: const EdgeInsets.fromLTRB(16, 4, 16, 24),
      itemCount: folders.length + visibleItems.length,
      separatorBuilder: (_, __) => const SizedBox(height: 9),
      itemBuilder: (context, index) {
        if (index >= folders.length) {
          final itemIndex = index - folders.length;
          final item = visibleItems[itemIndex];
          final isSelected = _selected.contains(item.id);
          return MediaTile(
            item: item,
            selected: isSelected,
            selectionMode: _selected.isNotEmpty,
            onLongPress: () => setState(() => _selected.add(item.id)),
            onTap: () {
              if (_selected.isNotEmpty) {
                setState(
                  () => isSelected
                      ? _selected.remove(item.id)
                      : _selected.add(item.id),
                );
              } else {
                widget.onOpen(visibleItems, itemIndex);
              }
            },
            onFavorite: () => widget.library.toggleFavorite(item.id),
            onMenu: (action) => _itemAction(item, action),
          );
        }
        final folder = folders[index];
        final itemCount = widget.library.items
            .where((item) => item.folderId == folder.id)
            .length;
        final childCount = widget.library.childFolders(folder.id).length;
        return Card(
          child: ListTile(
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(20),
            ),
            onTap: () => setState(() {
              _folderId = folder.id;
              _selected.clear();
            }),
            leading: const Icon(Icons.folder_rounded),
            title: Text(folder.name),
            subtitle: Text(
              '$itemCount ${itemCount == 1 ? 'item' : 'items'} · '
              '$childCount ${childCount == 1 ? 'folder' : 'folders'}',
            ),
            trailing: PopupMenuButton<String>(
              onSelected: (action) async {
                if (action == 'rename')
                  await _renameFolder(folder.id, folder.name);
                if (action == 'delete') await _deleteFolder(folder);
              },
              itemBuilder: (_) => const [
                PopupMenuItem(value: 'rename', child: Text('Rename')),
                PopupMenuItem(value: 'delete', child: Text('Delete folder')),
              ],
            ),
          ),
        );
      },
    );
  }

  void _goBackFolder() {
    final currentId = _folderId ?? rootFolderId;
    if (currentId == rootFolderId) {
      setState(() {
        _folderId = null;
        _selected.clear();
      });
      return;
    }
    final folder = widget.library.folders.firstWhere(
      (candidate) => candidate.id == currentId,
      orElse: () => const LibraryFolder(id: rootFolderId, name: 'Library'),
    );
    setState(() {
      _folderId = folder.parentId ?? rootFolderId;
      _selected.clear();
    });
  }

  Future<void> _createFolder() async {
    final name = await _askText('New folder', 'Folder name');
    if (name == null) return;
    await _runAction(
      () => widget.library.createFolder(
        name,
        parentId: _folderId ?? rootFolderId,
      ),
    );
  }

  Future<void> _renameFolder(String id, String oldName) async {
    final name = await _askText(
      'Rename folder',
      'Folder name',
      initialValue: oldName,
    );
    if (name == null) return;
    await _runAction(() => widget.library.renameFolder(id, name));
  }

  Future<void> _deleteFolder(LibraryFolder folder) async {
    final okay = await _confirm(
      'Delete “${folder.name}”?',
      'Items and subfolders will move to the parent folder. Duplicate folder names will get a suffix.',
    );
    if (okay) await widget.library.deleteFolder(folder.id);
  }

  Future<void> _itemAction(MediaItem item, String action) async {
    switch (action) {
      case 'details':
        await showModalBottomSheet<void>(
          context: context,
          showDragHandle: true,
          builder: (_) => SafeArea(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(24, 4, 24, 28),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    item.name,
                    style: Theme.of(context).textTheme.titleLarge,
                  ),
                  const SizedBox(height: 12),
                  Text(
                    '${item.kind == MediaKind.video ? 'Video' : 'Audio'}  ·  ${formatBytes(item.sizeBytes)}',
                  ),
                  if (item.durationMs > 0) ...[
                    const SizedBox(height: 5),
                    Text('Duration  ·  ${formatDuration(item.durationMs)}'),
                  ],
                  const SizedBox(height: 5),
                  Text('Stored inside PD PLAYER\'s private library.'),
                ],
              ),
            ),
          ),
        );
        break;
      case 'rename':
        final dot = item.name.lastIndexOf('.');
        final base = dot > 0 ? item.name.substring(0, dot) : item.name;
        final name = await _askText(
          'Rename file',
          'File name',
          initialValue: base,
        );
        if (name != null)
          await _runAction(() => widget.library.renameItem(item.id, name));
        break;
      case 'duplicate':
        await _runAction(() => widget.library.duplicateItem(item.id));
        break;
      case 'move':
        await _moveItems([item.id]);
        break;
      case 'delete':
        if (await _confirm(
          'Delete “${item.name}”?',
          'This removes the imported copy from PD PLAYER.',
        )) {
          await widget.library.deleteItems([item.id]);
        }
        break;
    }
  }

  Future<void> _moveSelected() async {
    await _moveItems(_selected.toList());
  }

  Future<void> _moveItems(List<String> ids) async {
    final target = await showDialog<String>(
      context: context,
      builder: (context) => SimpleDialog(
        title: const Text('Move to folder'),
        children: widget.library.folders.map((folder) {
          final path = widget.library
              .folderPath(folder.id)
              .map((part) => part.name)
              .join(' / ');
          return SimpleDialogOption(
            onPressed: () => Navigator.of(context).pop(folder.id),
            child: Text(path),
          );
        }).toList(),
      ),
    );
    if (target == null) return;
    await _runAction(() => widget.library.moveItems(ids, target));
    setState(_selected.clear);
  }

  Future<void> _deleteSelected() async {
    final count = _selected.length;
    if (await _confirm(
      'Delete $count selected ${count == 1 ? 'file' : 'files'}?',
      'This removes the imported copies from PD PLAYER.',
    )) {
      await widget.library.deleteItems(_selected);
      setState(_selected.clear);
    }
  }

  Future<String?> _askText(
    String title,
    String label, {
    String? initialValue,
  }) async {
    final field = TextEditingController(text: initialValue);
    final result = await showDialog<String>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(title),
        content: TextField(
          controller: field,
          autofocus: true,
          decoration: InputDecoration(labelText: label),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, field.text),
            child: const Text('Save'),
          ),
        ],
      ),
    );
    field.dispose();
    return result;
  }

  Future<bool> _confirm(String title, String message) async =>
      await showDialog<bool>(
        context: context,
        builder: (context) => AlertDialog(
          title: Text(title),
          content: Text(message),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context, false),
              child: const Text('Cancel'),
            ),
            FilledButton.tonal(
              onPressed: () => Navigator.pop(context, true),
              child: const Text('Confirm'),
            ),
          ],
        ),
      ) ??
      false;

  Future<void> _runAction(Future<void> Function() action) async {
    try {
      await action();
    } on Object catch (error) {
      if (mounted)
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
    }
  }
}

class SettingsScreen extends StatelessWidget {
  const SettingsScreen({required this.library, super.key});

  final LibraryController library;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Settings')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(18, 10, 18, 30),
        children: [
          Text(
            'Appearance',
            style: Theme.of(
              context,
            ).textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 8),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: SizedBox(
                width: double.infinity,
                child: SegmentedButton<ThemeMode>(
                  segments: const [
                    ButtonSegment(
                      value: ThemeMode.system,
                      label: Text('System'),
                      icon: Icon(Icons.settings_brightness_rounded),
                    ),
                    ButtonSegment(
                      value: ThemeMode.dark,
                      label: Text('Dark'),
                      icon: Icon(Icons.dark_mode_rounded),
                    ),
                    ButtonSegment(
                      value: ThemeMode.light,
                      label: Text('Light'),
                      icon: Icon(Icons.light_mode_rounded),
                    ),
                  ],
                  selected: {library.themeMode},
                  showSelectedIcon: false,
                  onSelectionChanged: (selection) =>
                      library.setThemeMode(selection.first),
                ),
              ),
            ),
          ),
          const SizedBox(height: 22),
          Text(
            'Privacy and storage',
            style: Theme.of(
              context,
            ).textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 8),
          Card(
            child: const ListTile(
              leading: Icon(Icons.shield_outlined),
              title: Text('Your library stays in the app'),
              subtitle: Text(
                'PD PLAYER has no account, ads, or required network service. The app does not upload your library.',
              ),
            ),
          ),
          const SizedBox(height: 22),
          Text(
            'About',
            style: Theme.of(
              context,
            ).textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 8),
          Card(
            child: const ListTile(
              leading: Icon(Icons.graphic_eq_rounded),
              title: Text('PD PLAYER'),
              subtitle: Text('Local media library · Version 0.1.0'),
            ),
          ),
        ],
      ),
    );
  }
}

class _ImportCard extends StatelessWidget {
  const _ImportCard({required this.onImport});

  final Future<void> Function() onImport;

  @override
  Widget build(BuildContext context) {
    final color = Theme.of(context).colorScheme.primary;
    return Card(
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onImport,
        child: Ink(
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
              colors: [
                color.withValues(alpha: 0.18),
                color.withValues(alpha: 0.04),
              ],
            ),
          ),
          child: Padding(
            padding: const EdgeInsets.all(22),
            child: Row(
              children: [
                Container(
                  width: 54,
                  height: 54,
                  decoration: BoxDecoration(
                    color: color.withValues(alpha: 0.16),
                    borderRadius: BorderRadius.circular(18),
                  ),
                  child: Icon(Icons.add_rounded, color: color, size: 30),
                ),
                const SizedBox(width: 16),
                const Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'Add media to your library',
                        style: TextStyle(
                          fontSize: 17,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      SizedBox(height: 5),
                      Text(
                        'Choose audio or video files from this device or Files.',
                        maxLines: 2,
                      ),
                    ],
                  ),
                ),
                const Icon(Icons.arrow_forward_rounded),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _SectionHeading extends StatelessWidget {
  const _SectionHeading({
    required this.title,
    required this.action,
    required this.onPressed,
  });

  final String title;
  final String? action;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) => Row(
    children: [
      Expanded(
        child: Text(
          title,
          style: Theme.of(
            context,
          ).textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w700),
        ),
      ),
      if (action != null)
        TextButton(onPressed: onPressed, child: Text(action!)),
    ],
  );
}

class _EmptyState extends StatelessWidget {
  const _EmptyState({
    required this.icon,
    required this.title,
    required this.message,
    this.action,
    this.onAction,
  });

  final IconData icon;
  final String title;
  final String message;
  final String? action;
  final VoidCallback? onAction;

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(32),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon, size: 58, color: Theme.of(context).colorScheme.primary),
          const SizedBox(height: 16),
          Text(
            title,
            textAlign: TextAlign.center,
            style: Theme.of(
              context,
            ).textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 7),
          Text(
            message,
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.bodyMedium?.copyWith(
              color: Theme.of(context).colorScheme.onSurfaceVariant,
            ),
          ),
          if (action != null) ...[
            const SizedBox(height: 18),
            FilledButton.icon(
              onPressed: onAction,
              icon: const Icon(Icons.add_rounded),
              label: Text(action!),
            ),
          ],
        ],
      ),
    ),
  );
}

class _BrandTitle extends StatelessWidget {
  const _BrandTitle();

  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      Container(
        width: 30,
        height: 30,
        decoration: BoxDecoration(
          color: Theme.of(context).colorScheme.primary,
          borderRadius: BorderRadius.circular(10),
        ),
        child: const Icon(
          Icons.play_arrow_rounded,
          color: Color(0xFF0B1011),
          size: 22,
        ),
      ),
      const SizedBox(width: 9),
      const Text('PD PLAYER'),
    ],
  );
}
