@file:JsModule("yjs")
@file:JsNonModule

package org.twonote.sync.crdt.interop

import kotlin.js.JsName

// Minimal externs for the yjs npm package used on JS/WasmJS targets.
// Full yjs types live at: https://github.com/yjs/yjs

external class Doc {
    fun getText(name: String): YText
    fun getMap(name: String): YMap
    fun transact(f: () -> Unit)
}

external class YText {
    fun insert(index: Int, text: String)
    @JsName("delete") fun deleteText(index: Int, length: Int)
    override fun toString(): String
}

external class YMap {
    fun set(key: String, value: Any?)
    @JsName("delete") fun deleteKey(key: String)
    fun get(key: String): Any?
    fun toJSON(): dynamic
}

@JsName("encodeStateAsUpdate")
external fun encodeStateAsUpdate(doc: Doc, encodedStateVector: ByteArray? = definedExternally): ByteArray

@JsName("encodeStateVector")
external fun encodeStateVector(doc: Doc): ByteArray

@JsName("applyUpdate")
external fun applyUpdate(doc: Doc, update: ByteArray)
