package org.twonote.plugins.ui

import androidx.compose.ui.input.pointer.PointerIcon

/** Returns the platform-native horizontal-resize cursor for use on sidebar drag handles. */
expect fun resizeCursor(): PointerIcon
