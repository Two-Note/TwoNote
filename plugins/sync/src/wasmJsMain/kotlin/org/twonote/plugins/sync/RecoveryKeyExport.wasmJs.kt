@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package org.twonote.plugins.sync

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

// Browser file download — Kotlin/WasmJS version.
// Kotlin String lives in Wasm linear memory; JsString must be passed across the
// Wasm↔JS boundary.  All DOM manipulation is done through top-level js() shims
// because js() must be the sole expression in a top-level function body.

private fun jsNewTextBlob(content: JsAny): JsAny =
    js("new Blob([content], {type: 'text/plain'})")

private fun jsCreateObjectUrl(blob: JsAny): JsAny =
    js("URL.createObjectURL(blob)")

private fun jsRevokeObjectUrl(url: JsAny): Unit =
    js("URL.revokeObjectURL(url)")

private fun jsCreateAnchor(): JsAny =
    js("document.createElement('a')")

private fun jsSetHref(anchor: JsAny, url: JsAny): Unit =
    js("anchor.href = url")

private fun jsSetDownload(anchor: JsAny, name: JsAny): Unit =
    js("anchor.download = name")

private fun jsDocumentBody(): JsAny =
    js("document.body")

private fun jsAppendChild(parent: JsAny, child: JsAny): Unit =
    js("parent.appendChild(child)")

private fun jsClick(element: JsAny): Unit =
    js("element.click()")

private fun jsRemoveChild(parent: JsAny, child: JsAny): Unit =
    js("parent.removeChild(child)")

private fun triggerDownload(content: String, filename: String): Boolean {
    return try {
        val jsContent  = content.toJsString()
        val jsFilename = filename.toJsString()
        val blob   = jsNewTextBlob(jsContent)
        val url    = jsCreateObjectUrl(blob)
        val anchor = jsCreateAnchor()
        jsSetHref(anchor, url)
        jsSetDownload(anchor, jsFilename)
        val body = jsDocumentBody()
        jsAppendChild(body, anchor)
        jsClick(anchor)
        jsRemoveChild(body, anchor)
        jsRevokeObjectUrl(url)
        true
    } catch (_: Throwable) {
        false
    }
}

actual fun saveRecoveryKeyToFile(content: String): Boolean =
    triggerDownload(content, "twonote-recovery-key.txt")

@Composable
actual fun rememberSaveFileLauncher(onResult: (Boolean) -> Unit): SaveFileLauncher {
    val onResultState = rememberUpdatedState(onResult)
    return remember {
        object : SaveFileLauncher {
            override fun launch(content: String, filename: String) {
                onResultState.value(triggerDownload(content, filename))
            }
        }
    }
}
