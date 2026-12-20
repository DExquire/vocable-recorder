package com.vocable.recorder.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

private val LightColors: ColorScheme = lightColorScheme(
    primary = IndigoP40,
    onPrimary = Color.White,
    primaryContainer = IndigoP90,
    onPrimaryContainer = IndigoP10,
    inversePrimary = IndigoP80,

    secondary = TealS40,
    onSecondary = Color.White,
    secondaryContainer = TealS90,
    onSecondaryContainer = TealS10,

    tertiary = ClayT40,
    onTertiary = Color.White,
    tertiaryContainer = ClayT90,
    onTertiaryContainer = ClayT10,

    background = PaperN99,
    onBackground = OnSurfaceLight,
    surface = PaperN99,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    surfaceTint = IndigoP40,

    surfaceBright = PaperN100,
    surfaceDim = PaperN90,
    surfaceContainerLowest = PaperN100,
    surfaceContainerLow = PaperN98,
    surfaceContainer = PaperN96,
    surfaceContainerHigh = PaperN94,
    surfaceContainerHighest = PaperN92,

    inverseSurface = InkN22,
    inverseOnSurface = InkN95,

    error = ErrorLight,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,

    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    scrim = Color.Black,
)

private val DarkColors: ColorScheme = darkColorScheme(
    primary = IndigoP80,
    onPrimary = IndigoP20,
    primaryContainer = IndigoP30,
    onPrimaryContainer = IndigoP95,
    inversePrimary = IndigoP40,

    secondary = TealS80,
    onSecondary = Color(0xFF00382F),
    secondaryContainer = TealS20,
    onSecondaryContainer = TealS90,

    tertiary = ClayT80,
    onTertiary = Color(0xFF552100),
    tertiaryContainer = ClayT20,
    onTertiaryContainer = ClayT90,

    background = InkN6,
    onBackground = InkN90,
    surface = InkN6,
    onSurface = InkN90,
    surfaceVariant = InkN30,
    onSurfaceVariant = OutlineVariantLight,
    surfaceTint = IndigoP80,

    surfaceBright = InkN24,
    surfaceDim = InkN6,
    surfaceContainerLowest = InkN4,
    surfaceContainerLow = InkN10,
    surfaceContainer = InkN12,
    surfaceContainerHigh = InkN17,
    surfaceContainerHighest = InkN22,

    inverseSurface = InkN90,
    inverseOnSurface = InkN22,

    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorContainerLight,

    outline = OutlineDark,
    outlineVariant = InkN30,
    scrim = Color.Black,
)

/**
 * The app theme.
 *
 * Dynamic colour is opt-in rather than the default. Vocable has one strong
 * accent and a recording red that has to stay red; letting the wallpaper
 * recolour both would cost more than the personalisation is worth here. The
 * parameter exists so the decision is visible and reversible rather than
 * accidental.
 */
@Composable
fun VocableTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val extendedColors = if (darkTheme) DarkVocableColors else LightVocableColors

    CompositionLocalProvider(
        LocalVocableColors provides extendedColors,
        LocalSpacing provides Spacing(),
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VocableTypography,
            shapes = VocableShapes,
            content = content,
        )
    }
}

/** `MaterialTheme.vocableColors` - the extended palette, read like any role. */
val MaterialTheme.vocableColors: VocableColors
    @Composable
    @ReadOnlyComposable
    get() = LocalVocableColors.current

/** `MaterialTheme.spacing` - the shared spacing scale. */
val MaterialTheme.spacing: Spacing
    @Composable
    @ReadOnlyComposable
    get() = LocalSpacing.current
