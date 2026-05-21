package org.twonote.plugins.ui

import androidx.compose.ui.input.pointer.PointerIcon

// Android has no cursor concept; return the default no-op icon.
actual fun resizeCursor(): PointerIcon = PointerIcon.Default
