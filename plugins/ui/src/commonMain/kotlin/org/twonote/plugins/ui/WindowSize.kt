package org.twonote.plugins.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material Design 3 window size classes for adaptive layouts.
 *
 * Based on [Material Design breakpoint guidelines](https://m3.material.io/foundations/layout/applying-layout/window-size-classes):
 * - [COMPACT]: width < 600dp (portrait phones)
 * - [MEDIUM]: 600dp ≤ width < 840dp (tablets, landscape phones)
 * - [EXPANDED]: width ≥ 840dp (desktops, large tablets)
 *
 * Use [basedOnWidth] to determine the appropriate size class from a [BoxWithConstraints.maxWidth] measurement.
 */
enum class WindowSize {
    /** Portrait phone screens (width < 600dp). */
    COMPACT,

    /** Tablets and landscape phones (600dp ≤ width < 840dp). */
    MEDIUM,

    /** Desktop and large tablets (width ≥ 840dp). */
    EXPANDED;

    companion object {
        /**
         * Determines the window size class based on available width.
         *
         * @param windowWidth Current window width in [Dp]; typically from [BoxWithConstraints.maxWidth].
         * @return [COMPACT], [MEDIUM], or [EXPANDED] based on Material Design 3 breakpoints.
         */
        fun basedOnWidth(windowWidth: Dp): WindowSize {
            return when {
                windowWidth < 600.dp -> COMPACT
                windowWidth < 840.dp -> MEDIUM
                else -> EXPANDED
            }
        }
    }
}