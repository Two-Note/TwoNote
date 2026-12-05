package org.twonote.twonote

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import kotlin.system.exitProcess
import org.jetbrains.compose.resources.decodeToImageBitmap

fun main() {
    val isLinux = System.getProperty("os.name").lowercase().contains("linux")
    val hasWayland = System.getenv("WAYLAND_DISPLAY") != null
    val forceAwt = System.getenv("TWONOTE_FORCE_AWT") == "1"

    if (isLinux && hasWayland && !forceAwt) {
        val launched = runCatching {
            val clazz = Class.forName("org.twonote.twonote.WaylandLauncherKt")
            val method = clazz.getMethod(
                "launchWaylandWindow",
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Function2::class.java,
            )
            val content: @Composable () -> Unit = { App() }
            method.invoke(null, "TwoNote", 1280, 800, content)
            true
        }.getOrElse { err ->
            val rootCause = (err as? java.lang.reflect.InvocationTargetException)?.cause ?: err
            System.err.println(
                "Wayland launcher unavailable, falling back to AWT: ${rootCause::class.simpleName}: ${rootCause.message}"
            )
            false
        }
        if (launched) exitProcess(0)
    }

    application {
        val icon = BitmapPainter(
            Thread.currentThread().contextClassLoader!!.getResourceAsStream("icon-512.png")!!.readAllBytes()
                .decodeToImageBitmap()
        )
        Window(
            onCloseRequest = ::exitApplication,
            title = "TwoNote",
            icon = icon,
        ) {
            App()
        }
    }
}