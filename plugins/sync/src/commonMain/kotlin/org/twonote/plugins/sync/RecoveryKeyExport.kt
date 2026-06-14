package org.twonote.plugins.sync

import androidx.compose.runtime.Composable

/**
 * Saves [content] as a text file to the platform's standard download location.
 *
 * Returns `true` on success.  On Android this writes directly to the public
 * Downloads directory without a picker; prefer [rememberSaveFileLauncher] on
 * Android so the user can choose the destination.
 *
 * - JVM (desktop): writes to `~/Downloads/twonote-recovery-key.txt`
 * - Android: writes to the public Downloads directory (legacy, no picker)
 * - Web (JS / WasmJS): triggers a browser file download
 */
expect fun saveRecoveryKeyToFile(content: String): Boolean

/**
 * A launcher that saves text content to a file.
 *
 * Obtain via [rememberSaveFileLauncher].  Platform behaviour:
 * - **Android** — opens the system file picker (Storage Access Framework) so
 *   the user can choose where to save the file.
 * - **JVM / web** — saves immediately (no picker) and calls [onResult] synchronously.
 */
interface SaveFileLauncher {
    /**
     * Initiate the save.
     *
     * @param content  the text content to write.
     * @param filename suggested file name; used as the default name in the Android picker.
     */
    fun launch(content: String, filename: String = "twonote-recovery-key.txt")
}

/**
 * Remember a [SaveFileLauncher] that calls [onResult] once the save attempt
 * finishes (`true` = success / file written, `false` = failure or user cancelled).
 *
 * Must be called unconditionally from a composable function body.
 */
@Composable
expect fun rememberSaveFileLauncher(onResult: (Boolean) -> Unit): SaveFileLauncher
