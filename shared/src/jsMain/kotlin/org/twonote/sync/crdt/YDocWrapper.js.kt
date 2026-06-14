package org.twonote.sync.crdt

import org.twonote.sync.crdt.interop.Doc
import org.twonote.sync.crdt.interop.YMap
import org.twonote.sync.crdt.interop.YText
import org.twonote.sync.crdt.interop.applyUpdate
import org.twonote.sync.crdt.interop.encodeStateAsUpdate
import org.twonote.sync.crdt.interop.encodeStateVector as yjsEncodeStateVector

actual class YDocWrapper actual constructor() {
    internal val doc = Doc()

    actual fun applyUpdate(update: ByteArray) {
        applyUpdate(doc, update)
    }

    actual fun encodeUpdate(sinceStateVector: ByteArray?): ByteArray {
        return encodeStateAsUpdate(doc, sinceStateVector)
    }

    actual fun encodeStateVector(): ByteArray {
        return yjsEncodeStateVector(doc)
    }

    actual fun getText(name: String): YTextWrapper = YTextWrapper(doc.getText(name))
    actual fun getMap(name: String): YMapWrapper   = YMapWrapper(doc.getMap(name))
}

actual class YTextWrapper(private val native: YText) {
    actual fun insert(index: Int, text: String) = native.insert(index, text)
    actual fun delete(index: Int, length: Int)  = native.deleteText(index, length)
    actual fun getContent(): String             = native.toString().unsafeCast<String>()
    actual override fun toString(): String      = native.toString().unsafeCast<String>()
}

actual class YMapWrapper(private val native: YMap) {
    actual fun set(key: String, value: String)  = native.set(key, value)
    actual fun delete(key: String)              = native.deleteKey(key)
    actual fun get(key: String): String?        = native.get(key)?.toString()
    actual fun entries(): Map<String, String> {
        val json = native.toJSON()
        val result = mutableMapOf<String, String>()
        val keys   = js("Object.keys(json)").unsafeCast<Array<String>>()
        for (key in keys) {
            val v = json[key]
            if (v != null) result[key] = v.toString()
        }
        return result
    }
}
