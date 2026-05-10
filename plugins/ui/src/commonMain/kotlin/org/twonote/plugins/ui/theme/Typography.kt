package org.twonote.plugins.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import org.jetbrains.compose.resources.Font
import twonote.plugins.ui.generated.resources.Res
import twonote.plugins.ui.generated.resources.inter
import twonote.plugins.ui.generated.resources.jetbrains_mono
import twonote.plugins.ui.generated.resources.plus_jakarta_sans

/**
 * Composition local providing the code/monospace [FontFamily] (JetBrains Mono) to the
 * composition tree. Falls back to [FontFamily.Monospace] if not provided.
 *
 * @see twoNoteFontFamilies
 */
val LocalCodeFontFamily = compositionLocalOf<FontFamily> { FontFamily.Monospace }

/**
 * Loads and returns the three bundled [FontFamily] instances used across all TwoNote themes.
 *
 * @return A [Triple] of `(body: Inter, display: Plus Jakarta Sans, code: JetBrains Mono)`.
 */
@Composable
fun twoNoteFontFamilies(): Triple<FontFamily, FontFamily, FontFamily> {
    val body = FontFamily(Font(Res.font.inter))
    val display = FontFamily(Font(Res.font.plus_jakarta_sans))
    val code = FontFamily(Font(Res.font.jetbrains_mono))
    return Triple(body, display, code)
}

/**
 * Builds the Material 3 [Typography] for TwoNote, applying Inter to body/label roles and
 * Plus Jakarta Sans to display/headline/title roles. All scale values are inherited from
 * the Material 3 baseline.
 *
 * @return A fully configured [Typography] instance.
 */
@Composable
fun twoNoteTypography(): Typography {
    val (bodyFontFamily, displayFontFamily, _) = twoNoteFontFamilies()
    val baseline = Typography()
    return Typography(
        displayLarge = baseline.displayLarge.copy(fontFamily = displayFontFamily),
        displayMedium = baseline.displayMedium.copy(fontFamily = displayFontFamily),
        displaySmall = baseline.displaySmall.copy(fontFamily = displayFontFamily),
        headlineLarge = baseline.headlineLarge.copy(fontFamily = displayFontFamily),
        headlineMedium = baseline.headlineMedium.copy(fontFamily = displayFontFamily),
        headlineSmall = baseline.headlineSmall.copy(fontFamily = displayFontFamily),
        titleLarge = baseline.titleLarge.copy(fontFamily = displayFontFamily),
        titleMedium = baseline.titleMedium.copy(fontFamily = displayFontFamily),
        titleSmall = baseline.titleSmall.copy(fontFamily = displayFontFamily),
        bodyLarge = baseline.bodyLarge.copy(fontFamily = bodyFontFamily),
        bodyMedium = baseline.bodyMedium.copy(fontFamily = bodyFontFamily),
        bodySmall = baseline.bodySmall.copy(fontFamily = bodyFontFamily),
        labelLarge = baseline.labelLarge.copy(fontFamily = bodyFontFamily),
        labelMedium = baseline.labelMedium.copy(fontFamily = bodyFontFamily),
        labelSmall = baseline.labelSmall.copy(fontFamily = bodyFontFamily),
    )
}
