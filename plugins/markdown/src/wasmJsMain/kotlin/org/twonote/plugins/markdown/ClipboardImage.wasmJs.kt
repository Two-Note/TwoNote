package org.twonote.plugins.markdown

internal actual fun hasClipboardImage(): Boolean = false

internal actual suspend fun readClipboardImage(): ClipboardImage? = null
