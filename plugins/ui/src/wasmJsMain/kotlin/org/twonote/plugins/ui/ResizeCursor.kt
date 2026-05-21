package org.twonote.plugins.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.fromKeyword

@OptIn(ExperimentalComposeUiApi::class)
actual fun resizeCursor(): PointerIcon = PointerIcon.fromKeyword("col-resize")
