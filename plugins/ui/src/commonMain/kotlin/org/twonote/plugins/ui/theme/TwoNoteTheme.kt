package org.twonote.plugins.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import org.twonote.plugins.ui.theme.dhbw.DhbwTheme
import org.twonote.plugins.ui.theme.forest.ForestTheme

/** Selects the active color theme applied to the entire application. */
enum class AppTheme {
    DHBW,
    FOREST,
}

/** Controls the WCAG contrast level used when resolving a [ColorScheme]. */
enum class Contrast {
    STANDARD,
    MEDIUM,
    HIGH,
}

/**
 * Data class holding all color schemes for a theme.
 */
data class ThemeColorSchemes(
    val standardLight: ColorScheme,
    val standardDark: ColorScheme,
    val mediumLight: ColorScheme,
    val mediumDark: ColorScheme,
    val highLight: ColorScheme,
    val highDark: ColorScheme
)

/**
 * Root theme composable for the application. Selects color schemes based on [theme]
 * and applies them via [TwoNoteThemeContent].
 *
 * @param theme The active [AppTheme]. Defaults to [AppTheme.DHBW].
 * @param darkTheme Whether to apply dark color schemes. Defaults to the system setting.
 * @param contrast The [Contrast] level for color scheme selection. Defaults to [Contrast.STANDARD].
 * @param content The composable content rendered within this theme.
 */
@Composable
fun TwoNoteTheme(
    theme: AppTheme = AppTheme.DHBW,
    darkTheme: Boolean = isSystemInDarkTheme(),
    contrast: Contrast = Contrast.STANDARD,
    content: @Composable () -> Unit
) {
    val (standardLight, standardDark, mediumLight, mediumDark, highLight, highDark) = when (theme) {
        AppTheme.DHBW -> DhbwTheme.colorSchemes()
        AppTheme.FOREST -> ForestTheme.colorSchemes()
    }
    
    TwoNoteThemeContent(
        darkTheme = darkTheme,
        contrast = contrast,
        standardLight = standardLight,
        standardDark = standardDark,
        mediumLight = mediumLight,
        mediumDark = mediumDark,
        highLight = highLight,
        highDark = highDark,
        content = content
    )
}

/**
 * Shared theme implementation used by all TwoNote theme variants. Selects the correct
 * [ColorScheme] from the provided light/dark × contrast matrix, then applies [MaterialTheme]
 * with [twoNoteTypography] and provides [LocalCodeFontFamily].
 *
 * @param darkTheme Whether to use dark color schemes.
 * @param contrast The [Contrast] level selecting between standard, medium, and high schemes.
 * @param standardLight [ColorScheme] for standard contrast, light mode.
 * @param standardDark [ColorScheme] for standard contrast, dark mode.
 * @param mediumLight [ColorScheme] for medium contrast, light mode.
 * @param mediumDark [ColorScheme] for medium contrast, dark mode.
 * @param highLight [ColorScheme] for high contrast, light mode.
 * @param highDark [ColorScheme] for high contrast, dark mode.
 * @param content The composable content rendered within this theme.
 */
@Composable
fun TwoNoteThemeContent(
    darkTheme: Boolean,
    contrast: Contrast,
    standardLight: ColorScheme,
    standardDark: ColorScheme,
    mediumLight: ColorScheme,
    mediumDark: ColorScheme,
    highLight: ColorScheme,
    highDark: ColorScheme,
    content: @Composable () -> Unit
) {
    val colorScheme = when (contrast) {
        Contrast.STANDARD -> if (darkTheme) standardDark else standardLight
        Contrast.MEDIUM   -> if (darkTheme) mediumDark   else mediumLight
        Contrast.HIGH     -> if (darkTheme) highDark     else highLight
    }
    val (_, _, codeFontFamily) = twoNoteFontFamilies()
    CompositionLocalProvider(LocalCodeFontFamily provides codeFontFamily) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = twoNoteTypography(),
            content = content
        )
    }
}

