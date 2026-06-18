package org.twonote.plugins.background

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer

actual class PdfPageRenderer actual constructor() {
    actual suspend fun renderPages(pdfBytes: ByteArray): List<ImageBitmap> = withContext(Dispatchers.IO) {
        val document = Loader.loadPDF(pdfBytes)
        val renderer = PDFRenderer(document)
        val pages = mutableListOf<ImageBitmap>()
        for (i in 0 until document.numberOfPages) {
            val bufferedImage = renderer.renderImageWithDPI(i, 150f)
            pages.add(bufferedImage.toComposeImageBitmap())
        }
        document.close()
        return@withContext pages
    }
}
