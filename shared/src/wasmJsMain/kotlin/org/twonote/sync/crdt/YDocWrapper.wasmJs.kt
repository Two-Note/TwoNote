@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package org.twonote.sync.crdt

// In Kotlin/WasmJS, js() MUST be the sole expression in a top-level function
// body or top-level property initialiser. It cannot appear inside class
// methods, lambdas, or branch expressions.
//
// globalThis.Yjs is set by composeApp/webpack.config.d/yjs-bootstrap.js which
// is prepended to the webpack entry by yjs-entry.js. This solves the
// require('yjs') problem: import-object.mjs is an ES module; `let require` is
// only defined in Node.js context and is undefined in browser, so
// js("require('yjs')") always throws. The bootstrap uses CJS require() at
// webpack bundle time and exposes the result on globalThis before wasm init.

// ── Uint8Array helpers ──────────────────────────────────────────────────────
// Kotlin ByteArray lives in Wasm linear memory and cannot be cast to JsAny.
// Bridging requires byte-by-byte copy through these top-level js() shims.

private fun jsNewUint8Array(size: Int): JsAny =
    js("new Uint8Array(size)")

private fun jsSetByteAt(arr: JsAny, index: Int, value: Int): Unit =
    js("arr[index] = value")

private fun jsGetLength(arr: JsAny): Int =
    js("arr.length")

private fun jsByteAt(arr: JsAny, index: Int): Int =
    js("arr[index]")

// ── ByteArray ↔ Uint8Array conversions ─────────────────────────────────────

private fun ByteArray.toUint8Array(): JsAny {
    val arr = jsNewUint8Array(size)
    for (i in indices) jsSetByteAt(arr, i, this[i].toInt() and 0xFF)
    return arr
}

private fun JsAny.toByteArray(): ByteArray {
    val length = jsGetLength(this)
    return ByteArray(length) { i -> jsByteAt(this, i).toByte() }
}

// ── JS array helpers (for entries() key iteration) ──────────────────────────

private fun jsArrayLength(arr: JsAny): Int =
    js("arr.length")

private fun jsArrayGet(arr: JsAny, index: Int): JsAny =
    js("arr[index]")

// ── Top-level js() shims ────────────────────────────────────────────────────

private fun jsYDocNew(): JsAny =
    js("new (globalThis.Yjs.Doc)()")

private fun jsApplyUpdate(doc: JsAny, update: JsAny): Unit =
    js("globalThis.Yjs.applyUpdate(doc, update)")

private fun jsEncodeStateAsUpdateWithSv(doc: JsAny, sv: JsAny): JsAny =
    js("globalThis.Yjs.encodeStateAsUpdate(doc, sv)")

private fun jsEncodeStateAsUpdateFull(doc: JsAny): JsAny =
    js("globalThis.Yjs.encodeStateAsUpdate(doc)")

private fun jsEncodeStateVector(doc: JsAny): JsAny =
    js("globalThis.Yjs.encodeStateVector(doc)")

private fun jsDocGetText(doc: JsAny, name: JsAny): JsAny =
    js("doc.getText(name)")

private fun jsDocGetMap(doc: JsAny, name: JsAny): JsAny =
    js("doc.getMap(name)")

private fun jsTextInsert(native: JsAny, index: Int, text: JsAny): Unit =
    js("native.insert(index, text)")

private fun jsTextDelete(native: JsAny, index: Int, length: Int): Unit =
    js("native.delete(index, length)")

private fun jsNativeToString(native: JsAny): JsAny =
    js("native.toString()")

private fun jsMapSet(native: JsAny, key: JsAny, value: JsAny): Unit =
    js("native.set(key, value)")

private fun jsMapDeleteKey(native: JsAny, key: JsAny): Unit =
    js("native.delete(key)")

private fun jsMapGet(native: JsAny, key: JsAny): JsAny? =
    js("native.get(key)")

private fun jsMapToJSON(native: JsAny): JsAny =
    js("native.toJSON()")

private fun jsObjectKeys(obj: JsAny): JsAny =
    js("Object.keys(obj)")

private fun jsGetProperty(obj: JsAny, key: JsAny): JsAny? =
    js("obj[key]")

// ── Actual implementations ──────────────────────────────────────────────────

actual class YDocWrapper actual constructor() {
    private val doc: JsAny = jsYDocNew()

    actual fun applyUpdate(update: ByteArray) {
        jsApplyUpdate(doc, update.toUint8Array())
    }

    actual fun encodeUpdate(sinceStateVector: ByteArray?): ByteArray {
        val raw: JsAny = if (sinceStateVector != null) {
            jsEncodeStateAsUpdateWithSv(doc, sinceStateVector.toUint8Array())
        } else {
            jsEncodeStateAsUpdateFull(doc)
        }
        return raw.toByteArray()
    }

    actual fun encodeStateVector(): ByteArray =
        jsEncodeStateVector(doc).toByteArray()

    actual fun getText(name: String): YTextWrapper =
        YTextWrapper(jsDocGetText(doc, name.toJsString()))

    actual fun getMap(name: String): YMapWrapper =
        YMapWrapper(jsDocGetMap(doc, name.toJsString()))
}

actual class YTextWrapper(private val native: JsAny) {
    actual fun insert(index: Int, text: String) =
        jsTextInsert(native, index, text.toJsString())

    actual fun delete(index: Int, length: Int) =
        jsTextDelete(native, index, length)

    actual fun getContent(): String =
        jsNativeToString(native).toString()

    actual override fun toString(): String = getContent()
}

actual class YMapWrapper(private val native: JsAny) {
    actual fun set(key: String, value: String) =
        jsMapSet(native, key.toJsString(), value.toJsString())

    actual fun delete(key: String) =
        jsMapDeleteKey(native, key.toJsString())

    actual fun get(key: String): String? =
        jsMapGet(native, key.toJsString())?.toString()

    actual fun entries(): Map<String, String> {
        val json: JsAny   = jsMapToJSON(native)
        val keysJs: JsAny = jsObjectKeys(json)
        val count = jsArrayLength(keysJs)
        return buildMap {
            for (i in 0 until count) {
                val key = jsArrayGet(keysJs, i).toString()
                val v: JsAny? = jsGetProperty(json, key.toJsString())
                if (v != null) put(key, v.toString())
            }
        }
    }
}
