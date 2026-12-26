package org.twonote.plugins.markdown

/**
 * Image bytes read from the system clipboard.
 */
internal class ClipboardImage(
    val bytes: ByteArray,
    val extension: String = "png",
)

/**
 * Returns `true` if the system clipboard currently holds an image.
 */
internal expect fun hasClipboardImage(): Boolean

/**
 * Reads an image from the system clipboard if one is present, or returns `null`.
 */
internal expect suspend fun readClipboardImage(): ClipboardImage?
