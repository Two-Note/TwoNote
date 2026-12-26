package org.twonote.plugins.markdown

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Graphics2D
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.nio.ByteBuffer
import javax.imageio.ImageIO

private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

internal actual fun hasClipboardImage(): Boolean {
    val hasAwt = runCatching {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        val transferable = clipboard.getContents(null) ?: return@runCatching false
        hasImageFlavor(transferable)
    }.getOrDefault(false)
    if (hasAwt) return true

    // Wayland fallback: check wl-paste --list-types if running under Wayland
    if (System.getenv("WAYLAND_DISPLAY") != null) {
        return runCatching {
            val proc = ProcessBuilder("wl-paste", "--list-types")
                .redirectErrorStream(true)
                .start()
            val types = proc.inputStream.bufferedReader().readText()
            proc.waitFor()
            types.lineSequence().any { it.trim().startsWith("image/", ignoreCase = true) }
        }.getOrDefault(false)
    }
    return false
}

private fun hasImageFlavor(transferable: Transferable): Boolean {
    for (flavor in transferable.transferDataFlavors) {
        val mime = flavor.mimeType.lowercase()
        if (flavor == DataFlavor.imageFlavor || mime.startsWith("image/")) return true
        if (flavor.isFlavorJavaFileListType) {
            @Suppress("UNCHECKED_CAST")
            val files = runCatching { transferable.getTransferData(flavor) as? List<File> }.getOrNull()
            if (files != null && files.any { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }) {
                return true
            }
        }
        if (mime.startsWith("text/uri-list")) {
            val text = runCatching { transferable.getTransferData(flavor)?.toString() }.getOrNull()
            if (text != null && parseUriListFiles(text).isNotEmpty()) return true
        }
    }
    return false
}

private fun parseUriListFiles(uriList: String): List<File> =
    uriList.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("file://") }
        .mapNotNull { line -> runCatching { File(URI(line)) }.getOrNull() }
        .filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
        .toList()

internal actual suspend fun readClipboardImage(): ClipboardImage? = withContext(Dispatchers.IO) {
    // 1. Try AWT clipboard flavors
    val awtImage = runCatching {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        val transferable = clipboard.getContents(null) ?: return@runCatching null

        // 1a. Any image/* MIME flavor (InputStream, ByteBuffer, ByteArray, Image)
        for (flavor in transferable.transferDataFlavors) {
            val mime = flavor.mimeType.lowercase()
            if (mime.startsWith("image/") && flavor != DataFlavor.imageFlavor) {
                val ext = mime.substringAfter("image/").substringBefore(";").trim().let {
                    if (it == "jpeg") "jpg" else if (it in IMAGE_EXTENSIONS) it else "png"
                }
                val data = runCatching { transferable.getTransferData(flavor) }.getOrNull()
                val bytes = when (data) {
                    is InputStream -> data.use { it.readBytes() }
                    is ByteArray -> data
                    is ByteBuffer -> ByteArray(data.remaining()).also { data.duplicate().get(it) }
                    is Image -> imageToPngBytes(data)
                    else -> null
                }
                if (bytes != null && bytes.isNotEmpty()) {
                    return@runCatching ClipboardImage(bytes, ext)
                }
            }
        }

        // 1b. Standard AWT DataFlavor.imageFlavor
        if (transferable.isDataFlavorSupported(DataFlavor.imageFlavor)) {
            val image = transferable.getTransferData(DataFlavor.imageFlavor) as? Image
            if (image != null) {
                return@runCatching ClipboardImage(imageToPngBytes(image), "png")
            }
        }

        // 1c. Copied image file (javaFileListFlavor)
        if (transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            @Suppress("UNCHECKED_CAST")
            val files = transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>
            val imgFile = files?.firstOrNull { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
            if (imgFile != null) {
                return@runCatching ClipboardImage(imgFile.readBytes(), imgFile.extension.lowercase())
            }
        }

        // 1d. text/uri-list
        for (flavor in transferable.transferDataFlavors) {
            if (flavor.mimeType.lowercase().startsWith("text/uri-list")) {
                val text = runCatching { transferable.getTransferData(flavor)?.toString() }.getOrNull()
                val imgFile = text?.let { parseUriListFiles(it).firstOrNull() }
                if (imgFile != null) {
                    return@runCatching ClipboardImage(imgFile.readBytes(), imgFile.extension.lowercase())
                }
            }
        }
        null
    }.getOrNull()
    if (awtImage != null) return@withContext awtImage

    // 2. Wayland fallback via wl-paste
    if (System.getenv("WAYLAND_DISPLAY") != null) {
        return@withContext runCatching {
            val typesProc = ProcessBuilder("wl-paste", "--list-types").start()
            val types = typesProc.inputStream.bufferedReader().readLines().map { it.trim() }
            typesProc.waitFor()
            val mime = types.firstOrNull { it == "image/png" }
                ?: types.firstOrNull { it.startsWith("image/", ignoreCase = true) }
                ?: return@runCatching null
            val ext = mime.substringAfter("image/").lowercase().let {
                if (it == "jpeg") "jpg" else if (it in IMAGE_EXTENSIONS) it else "png"
            }
            val pasteProc = ProcessBuilder("wl-paste", "--type", mime).start()
            val bytes = pasteProc.inputStream.use { it.readBytes() }
            pasteProc.waitFor()
            if (bytes.isNotEmpty()) ClipboardImage(bytes, ext) else null
        }.getOrNull()
    }

    null
}

private fun imageToPngBytes(image: Image): ByteArray {
    val buffered = if (image is BufferedImage) {
        image
    } else {
        val w = image.getWidth(null).coerceAtLeast(1)
        val h = image.getHeight(null).coerceAtLeast(1)
        BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { bi ->
            val g: Graphics2D = bi.createGraphics()
            g.drawImage(image, 0, 0, null)
            g.dispose()
        }
    }
    val out = ByteArrayOutputStream()
    ImageIO.write(buffered, "png", out)
    return out.toByteArray()
}
