package org.twonote.sync.crdt

/**
 * Multiplatform wrapper around a Yrs `Doc`.
 *
 * - JVM / Android: backed by the `yrs` Rust crate via Gobley UniFFI.
 * - JS / WasmJS: backed by the `ywasm` npm package.
 *
 * Always construct with the no-arg constructor: `YDocWrapper()`.
 */
expect class YDocWrapper() {
    /** Apply a v1 Yrs encoded update to this document. */
    fun applyUpdate(update: ByteArray)

    /**
     * Encode the document state as a v1 update.
     *
     * @param sinceStateVector If non-null, encodes only the delta since that state
     *                         vector. If null, encodes the complete document state.
     */
    fun encodeUpdate(sinceStateVector: ByteArray? = null): ByteArray

    /** Encode the current state vector. */
    fun encodeStateVector(): ByteArray

    /** Get (or create) the named [YTextWrapper] shared type. */
    fun getText(name: String): YTextWrapper

    /** Get (or create) the named [YMapWrapper] shared type. */
    fun getMap(name: String): YMapWrapper
}
