import 'package:material_ui/material_ui.dart';

import 'screens/library_shell.dart';
import 'services/library_controller.dart';

class PdPlayerApp extends StatelessWidget {
  const PdPlayerApp({required this.library, super.key});

  final LibraryController library;

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: library,
      builder: (context, _) => MaterialApp(
        title: 'PD PLAYER',
        debugShowCheckedModeBanner: false,
        themeMode: library.themeMode,
        theme: _theme(Brightness.light),
        darkTheme: _theme(Brightness.dark),
        home: LibraryShell(library: library),
      ),
    );
  }

  ThemeData _theme(Brightness brightness) {
    final dark = brightness == Brightness.dark;
    final scheme = ColorScheme.fromSeed(
      seedColor: const Color(0xFF76E7B2),
      brightness: brightness,
      surface: dark ? const Color(0xFF101617) : const Color(0xFFF7F9F8),
    );
    return ThemeData(
      useMaterial3: true,
      brightness: brightness,
      colorScheme: scheme,
      scaffoldBackgroundColor: dark
          ? const Color(0xFF0B1011)
          : const Color(0xFFF7F9F8),
      appBarTheme: AppBarTheme(
        backgroundColor: dark
            ? const Color(0xFF0B1011)
            : const Color(0xFFF7F9F8),
        surfaceTintColor: Colors.transparent,
        titleTextStyle: TextStyle(
          color: scheme.onSurface,
          fontSize: 19,
          fontWeight: FontWeight.w700,
          letterSpacing: 0.2,
        ),
      ),
      cardTheme: CardThemeData(
        color: dark ? const Color(0xFF151D1E) : Colors.white,
        surfaceTintColor: Colors.transparent,
        margin: EdgeInsets.zero,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
      ),
      dividerColor: dark ? const Color(0xFF273132) : const Color(0xFFE3E9E6),
      inputDecorationTheme: InputDecorationTheme(
        filled: true,
        fillColor: dark ? const Color(0xFF172021) : Colors.white,
        border: OutlineInputBorder(
          borderRadius: BorderRadius.circular(16),
          borderSide: BorderSide.none,
        ),
      ),
    );
  }
}
