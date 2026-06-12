package org.twonote.plugins.filetree

import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import java.awt.FileDialog
import java.awt.Frame
import javax.swing.SwingUtilities

actual fun isDesktop(): Boolean = true

actual suspend fun pickDirectory(): String? = suspendCancellableCoroutine { continuation ->
    SwingUtilities.invokeLater {
        try {
            val dialog = FileDialog(null as Frame?, "Select Workspace Directory", FileDialog.LOAD)
            dialog.isVisible = true
            val dir = dialog.directory
            val file = dialog.file
            continuation.resume(
                if (file != null) "$dir$file" else dir
            )
        } catch (e: Exception) {
            continuation.resume(null)
        }
    }
}