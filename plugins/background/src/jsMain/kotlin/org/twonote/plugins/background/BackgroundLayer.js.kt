package org.twonote.plugins.background

import androidx.compose.ui.graphics.ImageBitmap

actual class PdfPageRenderer actual constructor() {
    actual suspend fun renderPages(pdfBytes: ByteArray): List<ImageBitmap> {
        // PDF rendering is not supported on JS
        return emptyList()
    }
}
