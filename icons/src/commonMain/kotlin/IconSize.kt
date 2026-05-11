package org.twonote.icons

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Standardized icon size presets for use with [AppSvgIcon].
 *
 * @property value The concrete [Dp] dimension applied to the icon's width and height.
 */
enum class IconSize(val value: Dp) {
    /** 24×24 dp — suitable for inline or toolbar icons. */
    SMALL(24.dp),

    /** 40×40 dp — default size for most UI contexts. */
    MEDIUM(40.dp),

    /** 64×64 dp — suitable for prominent or decorative icons. */
    LARGE(64.dp)
}