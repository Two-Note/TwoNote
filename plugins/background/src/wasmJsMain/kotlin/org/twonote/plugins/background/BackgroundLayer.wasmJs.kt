@file:OptIn(ExperimentalWasmJsInterop::class)

package org.twonote.plugins.background

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.delay
import org.jetbrains.skia.Image
import kotlin.js.JsAny

private fun jsInitPdfRenderer(): Unit = js("""(function() {
    if (!window._twonotePdfRenderStore) {
        window._twonotePdfRenderStore = {};
    }
})()""")

private fun jsIsPdfLibReady(): Boolean = js("typeof globalThis.pdfjsLib !== 'undefined'")

private fun jsRenderPdfAsync(id: Int, latin1Bytes: String): Unit = js("""(function(id, s) {
    const len = s.length;
    const u8 = new Uint8Array(len);
    for (let i = 0; i < len; i++) u8[i] = s.charCodeAt(i);
    (async function() {
        try {
            globalThis.pdfjsLib.GlobalWorkerOptions.workerSrc = 'pdf.worker.min.js';
            const pdf = await globalThis.pdfjsLib.getDocument({data: u8}).promise;
            const pages = [];
            for (let i = 1; i <= pdf.numPages; i++) {
                const page = await pdf.getPage(i);
                const viewport = page.getViewport({scale: 1.5});
                const canvas = new OffscreenCanvas(viewport.width, viewport.height);
                const ctx = canvas.getContext('2d');
                await page.render({canvasContext: ctx, viewport}).promise;
                const blob = await canvas.convertToBlob({type: 'image/png'});
                const buf = await blob.arrayBuffer();
                const bytes = new Uint8Array(buf);
                let str = '';
                const chunkSize = 8192;
                for (let j = 0; j < bytes.length; j += chunkSize) {
                    const end = Math.min(j + chunkSize, bytes.length);
                    const chunk = bytes.subarray(j, end);
                    str += String.fromCharCode.apply(null, chunk);
                }
                pages.push({width: viewport.width, height: viewport.height, data: str});
            }
            window._twonotePdfRenderStore[id] = {pages: pages};
        } catch (err) {
            window._twonotePdfRenderStore[id] = {error: err.message};
        }
    })();
})(id, latin1Bytes)""")

private fun jsConsumeRenderResult(id: Int): JsAny? = js("""(function(id) {
    const r = window._twonotePdfRenderStore[id];
    if (!r) return null;
    delete window._twonotePdfRenderStore[id];
    return r;
})(id)""")

private fun getResponseError(obj: JsAny): JsAny? = js("(obj && obj.error) ? obj.error : null")

private fun getPageCount(obj: JsAny): Int = js("((o) => (o && o.pages) ? o.pages.length : 0)(obj)")

private fun getPageDataAsLatin1(obj: JsAny, index: Int): String = js("((o, i) => o.pages[i].data)(obj, index)")

actual class PdfPageRenderer actual constructor() {
    private var renderIdCounter = 0

    actual suspend fun renderPages(pdfBytes: ByteArray): List<ImageBitmap> {
        jsInitPdfRenderer()
        while (!jsIsPdfLibReady()) delay(10)

        val id = ++renderIdCounter

        val latin1 = buildString(pdfBytes.size) {
            for (b in pdfBytes) {
                append((b.toInt() and 0xFF).toChar())
            }
        }
        jsRenderPdfAsync(id, latin1)

        val response = awaitResult(id)
        val error = getResponseError(response)
        if (error != null) throw Exception(error.toString())

        val pageCount = getPageCount(response)
        val pages = mutableListOf<ImageBitmap>()
        for (i in 0 until pageCount) {
            val dataStr: String = getPageDataAsLatin1(response, i)
            val bytes = ByteArray(dataStr.length) { j ->
                dataStr[j].code.toByte()
            }
            val image = Image.makeFromEncoded(bytes)
            pages.add(image.toComposeImageBitmap())
        }
        return pages
    }

    private suspend fun awaitResult(id: Int): JsAny {
        while (true) {
            val response = jsConsumeRenderResult(id)
            if (response != null) return response
            delay(10)
        }
    }
}
