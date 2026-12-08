package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.ThemeMode

object PdColors {
    val MintDark = Color(0xFF76E7B2)
    val MintDarkHover = Color(0xFF64DBA3)
    val MintLight = Color(0xFF118C57)
    val MintLightVibrant = Color(0xFF16A368)

    val DarkBg = Color(0xFF0B1011)
    val DarkNav = Color(0xFF101617)
    val DarkSurface = Color(0xFF151D1E)
    val DarkSurfaceHigh = Color(0xFF1B2425)
    val DarkSurfaceOverlay = Color(0xFF202627)
    val DarkOutline = Color(0xFF273132)
    val DarkTextPrimary = Color(0xFFE6ECEA)
    val DarkTextSecondary = Color(0xFF8EA09B)
    val DarkError = Color(0xFFF87171)

    val LightBg = Color(0xFFF7F9F8)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceVariant = Color(0xFFEEF3F1)
    val LightOutline = Color(0xFFE3E9E6)
    val LightTextPrimary = Color(0xFF121917)
    val LightTextSecondary = Color(0xFF576762)
    val LightError = Color(0xFFDC2626)
}

private val DarkColorScheme = darkColorScheme(
    primary = PdColors.MintDark,
    onPrimary = PdColors.DarkBg,
    primaryContainer = PdColors.MintDark.copy(alpha = 0.16f),
    onPrimaryContainer = PdColors.MintDark,
    secondary = PdColors.MintDark,
    onSecondary = PdColors.DarkBg,
    background = PdColors.DarkBg,
    onBackground = PdColors.DarkTextPrimary,
    surface = PdColors.DarkSurface,
    onSurface = PdColors.DarkTextPrimary,
    surfaceVariant = PdColors.DarkNav,
    onSurfaceVariant = PdColors.DarkTextSecondary,
    surfaceContainer = PdColors.DarkSurface,
    surfaceContainerHigh = PdColors.DarkSurfaceHigh,
    surfaceContainerLow = PdColors.DarkNav,
    outline = PdColors.DarkOutline,
    outlineVariant = PdColors.DarkOutline,
    error = PdColors.DarkError,
    onError = PdColors.DarkBg
)

private val LightColorScheme = lightColorScheme(
    primary = PdColors.MintLight,
    onPrimary = Color.White,
    primaryContainer = PdColors.MintLightVibrant.copy(alpha = 0.14f),
    onPrimaryContainer = PdColors.MintLight,
    secondary = PdColors.MintLightVibrant,
    onSecondary = Color.White,
    background = PdColors.LightBg,
    onBackground = PdColors.LightTextPrimary,
    surface = PdColors.LightSurface,
    onSurface = PdColors.LightTextPrimary,
    surfaceVariant = PdColors.LightSurfaceVariant,
    onSurfaceVariant = PdColors.LightTextSecondary,
    surfaceContainer = PdColors.LightSurface,
    surfaceContainerHigh = PdColors.LightSurfaceVariant,
    surfaceContainerLow = PdColors.LightBg,
    outline = PdColors.LightOutline,
    outlineVariant = PdColors.LightOutline,
    error = PdColors.LightError,
    onError = Color.White
)

val PlusJakartaSansFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
    Font(R.font.plus_jakarta_sans, FontWeight.ExtraBold)
)

val JetBrainsMonoFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold)
)

val PdTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.2.sp
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun PdPlayerTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    MaterialTheme(
        colorScheme = if (isDark) DarkColorScheme else LightColorScheme,
        typography = PdTypography,
        content = content
    )
}
