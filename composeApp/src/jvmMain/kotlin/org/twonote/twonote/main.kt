package org.twonote.twonote

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import org.jetbrains.compose.resources.decodeToImageBitmap
import java.io.InputStream

fun main() = application {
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