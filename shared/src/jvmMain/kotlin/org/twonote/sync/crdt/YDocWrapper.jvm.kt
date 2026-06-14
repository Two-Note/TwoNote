package org.twonote.sync.crdt

import uniffi.twonote_crdt.YDocWrapper as NativeYDoc
import uniffi.twonote_crdt.YTextWrapper as NativeYText
import uniffi.twonote_crdt.YMapWrapper as NativeYMap

actual class YDocWrapper actual constructor() {
    private val native = NativeYDoc()

    actual fun applyUpdate(update: ByteArray) {
        native.applyUpdate(update)
    }

    actual fun encodeUpdate(sinceStateVector: ByteArray?): ByteArray {
        return native.encodeUpdate(sinceStateVector)
    }

    actual fun encodeStateVector(): ByteArray {
        return native.encodeStateVector()
    }

    actual fun getText(name: String): YTextWrapper = YTextWrapper(native.getText(name))
    actual fun getMap(name: String): YMapWrapper   = YMapWrapper(native.getMap(name))
}

actual class YTextWrapper(private val native: NativeYText) {
    actual fun insert(index: Int, text: String) = native.insert(index.toUInt(), text)
    actual fun delete(index: Int, length: Int)  = native.delete(index.toUInt(), length.toUInt())
    actual fun getContent(): String             = native.getContent()
    actual override fun toString(): String      = native.getContent()
}

actual class YMapWrapper(private val native: NativeYMap) {
    actual fun set(key: String, value: String) = native.set(key, value)
    actual fun delete(key: String)             = native.delete(key)
    actual fun get(key: String): String?       = native.get(key)
    actual fun entries(): Map<String, String>  = native.entries().associate { it.key to it.value }
}
