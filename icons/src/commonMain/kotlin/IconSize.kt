package org.twonote.icons

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Standardized icon size presets for use with [AppSvgIcon].
 *
 * @property value The concrete [Dp] dimension applied to the icon's width and height.
 */
enum class IconSize(val value: Dp) {
    /** 24×24 dp — primary mobile navigation. */
    LARGE_MOBILE(24.dp),

    /** 20×20 dp — primary desktop-tools. */
    LARGE_DESKTOP(24.dp),

    /** 18×18 dp — secondary action / panel-header. */
    MEDIUM(18.dp),

    /** 16×16 dp — tertiary action / lists. */
    SMALL(16.dp),

    /** 14×14 dp — Tab bar / Inline. */
    XS(14.dp),

    /** 12×12 dp — Chevrons, Close-Buttons, Badges. */
    TINY(12.dp),

}