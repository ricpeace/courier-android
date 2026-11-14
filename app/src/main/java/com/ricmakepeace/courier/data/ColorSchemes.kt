package com.ricmakepeace.courier.data

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/*
 * Courier's own colour schemes, shared by the app's theme (ui/Theme.kt) and the home-screen widget
 * (widget/), so neither depends on the other. Colour values only; nothing here draws.
 */

// Fallback for phones without wallpaper colours (before Android 12): Material's tonal scheme
// generated from Courier's blue (#2F6BFF) with the "fidelity" variant, so the blue stays recognisable.
val CourierLightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF0051DF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF2F6BFF),
    onPrimaryContainer = Color(0xFF000318),
    inversePrimary = Color(0xFFB5C4FF),
    secondary = Color(0xFF475B9C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFA2B6FD),
    onSecondaryContainer = Color(0xFF314685),
    tertiary = Color(0xFFA33E00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCB4F00),
    onTertiaryContainer = Color(0xFFFFFFFF),
    background = Color(0xFFFAF8FF),
    onBackground = Color(0xFF191B24),
    surface = Color(0xFFFAF8FF),
    onSurface = Color(0xFF191B24),
    surfaceVariant = Color(0xFFDFE1F4),
    onSurfaceVariant = Color(0xFF434655),
    surfaceTint = Color(0xFF0051E0),
    inverseSurface = Color(0xFF2E3039),
    inverseOnSurface = Color(0xFFF0F0FC),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    outline = Color(0xFF737687),
    outlineVariant = Color(0xFFC3C5D8),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFAF8FF),
    surfaceContainer = Color(0xFFEDEDF9),
    surfaceContainerHigh = Color(0xFFE7E7F4),
    surfaceContainerHighest = Color(0xFFE1E1EE),
    surfaceContainerLow = Color(0xFFF3F3FF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD9D9E5),
)

val CourierDarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFFB5C4FF),
    onPrimary = Color(0xFF00297A),
    primaryContainer = Color(0xFF2F6BFF),
    onPrimaryContainer = Color(0xFF000318),
    inversePrimary = Color(0xFF0051E0),
    secondary = Color(0xFFB5C4FF),
    onSecondary = Color(0xFF142C6A),
    secondaryContainer = Color(0xFF2E4382),
    onSecondaryContainer = Color(0xFF9EB2F9),
    tertiary = Color(0xFFFFB596),
    onTertiary = Color(0xFF581E00),
    tertiaryContainer = Color(0xFFCB4F00),
    onTertiaryContainer = Color(0xFFFFFFFF),
    background = Color(0xFF11131B),
    onBackground = Color(0xFFE1E1EE),
    surface = Color(0xFF11131B),
    onSurface = Color(0xFFE1E1EE),
    surfaceVariant = Color(0xFF434655),
    onSurfaceVariant = Color(0xFFC3C5D8),
    surfaceTint = Color(0xFFB5C4FF),
    inverseSurface = Color(0xFFE1E1EE),
    inverseOnSurface = Color(0xFF2E3039),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF8D90A1),
    outlineVariant = Color(0xFF434655),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF373942),
    surfaceContainer = Color(0xFF1D1F28),
    surfaceContainerHigh = Color(0xFF282A33),
    surfaceContainerHighest = Color(0xFF32343E),
    surfaceContainerLow = Color(0xFF191B24),
    surfaceContainerLowest = Color(0xFF0C0E16),
    surfaceDim = Color(0xFF11131B),
)
