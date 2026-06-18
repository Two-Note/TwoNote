package org.twonote.plugins.background

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

actual class PdfPageRenderer actual constructor() {
    actual suspend fun renderPages(pdfBytes: ByteArray): List<ImageBitmap> = withContext(Dispatchers.IO) {
        val tempFile = File.createTempFile("pdf_bg", ".pdf")
        tempFile.deleteOnExit()
        FileOutputStream(tempFile).use { fos ->
            fos.write(pdfBytes)
        }

        val pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        val pages = mutableListOf<ImageBitmap>()

        for (i in 0 until renderer.pageCount) {
            val page = renderer.openPage(i)
            val width = page.width * 2
            val height = page.height * 2
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            pages.add(bitmap.asImageBitmap())
            page.close()
        }

        renderer.close()
        pfd.close()
        tempFile.delete()

        return@withContext pages
    }
}
