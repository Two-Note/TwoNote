package org.twonote.plugins.filetree

/** Non-desktop platforms are never considered desktop. */
actual fun isDesktop(): Boolean = false

/** No directory picker available on this platform. */
actual suspend fun pickDirectory(): String? = null
