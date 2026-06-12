package org.twonote.plugins.filetree

/** Returns `true` when running on a desktop platform (JVM). */
expect fun isDesktop(): Boolean

/**
 * Opens a native directory picker dialog.
 * @return The selected absolute path, or `null` if the user cancelled the dialog.
 *         Non-desktop platforms return `null` immediately.
 */
expect suspend fun pickDirectory(): String?
