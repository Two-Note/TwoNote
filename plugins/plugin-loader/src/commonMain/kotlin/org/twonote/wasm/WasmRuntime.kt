package org.twonote.wasm

fun interface HostFunctionHandler {
    fun handle(args: LongArray): LongArray
}

interface WasmInstance : AutoCloseable {
    fun callExported(functionName: String, vararg args: String): String
    fun callExportedI32(functionName: String, vararg args: Int): Int

    /** Call an exported function that returns void (no result). */
    fun callExportedVoid(functionName: String, vararg args: Int)

    fun setHostFunctionHandler(module: String, name: String, handler: HostFunctionHandler)
    fun readString(ptr: UInt, len: UInt): String
    fun writeString(s: String, ptr: UInt, maxLen: UInt): UInt
    fun allocate(size: UInt): UInt
    fun deallocate(ptr: UInt, size: UInt)

    /**
     * Reads a null-terminated UTF-8 string starting at [ptr] without copying all of linear memory.
     * @return Pair of the decoded string and total byte length including the null terminator.
     */
    fun readNullTerminatedString(ptr: UInt, maxBytes: Int = 4 * 1024 * 1024): Pair<String, Int>

    /** Unsafe: direct access to raw linear memory. Prefer readString/writeString. */
    fun memory(): ByteArray

    override fun close()
}

interface WasmRuntime {
    suspend fun load(wasmBytes: ByteArray): WasmInstance
    fun unload(instance: WasmInstance)

    companion object {
        fun getInstance(): WasmRuntime = PlatformWasmRuntime.getInstance()
    }
}

internal expect object PlatformWasmRuntime {
    fun getInstance(): WasmRuntime
}
