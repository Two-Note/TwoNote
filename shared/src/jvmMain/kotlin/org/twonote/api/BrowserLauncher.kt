package org.twonote.shared

import java.awt.Desktop
import java.net.URI

/**
 * Open [url] in the system browser.
 *
 * [Desktop.browse] is not available in headless or non-GNOME Linux environments (e.g. when
 * the app is launched via `./gradlew jvmRun`), so we fall back to the OS-native command.
 */
fun browsePlatform(url: String) {
    val uri = URI(url)
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(uri)
        return
    }
    val os = System.getProperty("os.name").lowercase()
    val command: Array<String> = when {
        os.contains("linux") -> arrayOf("xdg-open", url)
        os.contains("mac")   -> arrayOf("open", url)
        os.contains("win")   -> arrayOf("rundll32", "url.dll,FileProtocolHandler", url)
        else -> throw UnsupportedOperationException("Cannot open browser on platform: $os")
    }
    ProcessBuilder(*command)
        .inheritIO()
        .start()
}

