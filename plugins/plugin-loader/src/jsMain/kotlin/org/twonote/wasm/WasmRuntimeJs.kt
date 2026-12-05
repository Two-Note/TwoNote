package org.twonote.wasm

import kotlin.js.Promise
import kotlinx.coroutines.await

private const val MAX_MEMORY_BYTES = 512 * 65536
private const val MAX_HOST_STRING_BYTES = 4 * 1024 * 1024L

internal actual object PlatformWasmRuntime {
    actual fun getInstance(): WasmRuntime = JsWasmRuntime
}

private object JsWasmRuntime : WasmRuntime {
    override suspend fun load(wasmBytes: ByteArray): WasmInstance {
        val handlerMap = mutableMapOf<String, MutableMap<String, HostFunctionHandler>>()
        val importObject = buildImportObject(handlerMap)

        val result = Promise<dynamic> { resolve, reject ->
            js("WebAssembly.instantiate(wasmBytes, importObject)").then(resolve, reject)
        }.await().unsafeCast<JsWebAssemblyResult>()

        val mem = result.instance.exports.memory
        if (mem != null && mem.buffer != null) {
            val byteLen = js("mem.buffer.byteLength").unsafeCast<Int>()
            if (byteLen > MAX_MEMORY_BYTES) {
                throw RuntimeException("Wasm module memory ($byteLen bytes) exceeds limit ($MAX_MEMORY_BYTES bytes)")
            }
        }

        return JsWasmInstance(result.instance, handlerMap)
    }

    override fun unload(instance: WasmInstance) {
        instance.close()
    }

    private fun makeVariadicHostWrapper(fn: (dynamic) -> Int): dynamic =
        js("(function() { return fn(Array.prototype.slice.call(arguments)); })")

    private fun buildImportObject(
        handlerMap: MutableMap<String, MutableMap<String, HostFunctionHandler>>
    ): dynamic {
        val host = js("({})")
        val hostModule = js("({})")
        host.host = hostModule

        // Names must match the Rust SDK's #[link(wasm_import_module = "host")] in ffi.rs
        val hostFunctionNames = listOf(
            "host_register_capability", "host_publish_event", "host_subscribe_event",
            "host_send_request", "host_launch_ui", "host_close_ui", "host_log",
            "host_register_contract", "host_resolve_contract"
        )

        for (name in hostFunctionNames) {
            val wrapper: (dynamic) -> Int = { argsArray ->
                val handler = handlerMap["host"]?.get(name)
                    ?: throw RuntimeException("Host function host.$name not registered")
                val len = argsArray.length.unsafeCast<Int>()
                val longArgs = LongArray(len) { i ->
                    val v = argsArray[i]
                    if (js("typeof v === 'bigint'").unsafeCast<Boolean>()) {
                        v.toString().toLong()
                    } else {
                        (v as Number).toLong()
                    }
                }
                val res = handler.handle(longArgs)
                if (res.isNotEmpty()) res[0].toInt() else 0
            }
            hostModule[name] = makeVariadicHostWrapper(wrapper)
        }

        return host
    }
}

private external class JsWebAssemblyResult {
    val instance: dynamic
}

private class JsWasmInstance(
    private val instance: dynamic,
    private val handlerMap: MutableMap<String, MutableMap<String, HostFunctionHandler>>
) : WasmInstance {

    private fun memoryBuffer(): dynamic {
        val mem = instance.exports.memory
        if (mem == null || mem.buffer == null) {
            throw RuntimeException("Wasm module has no linear memory")
        }
        val buf = mem.buffer
        val byteLen = js("buf.byteLength").unsafeCast<Int>()
        if (byteLen > MAX_MEMORY_BYTES) {
            throw RuntimeException("Wasm module memory ($byteLen bytes) exceeds limit ($MAX_MEMORY_BYTES bytes)")
        }
        return buf
    }

    override fun callExported(functionName: String, vararg args: String): String {
        val func = instance.exports[functionName] ?: throw RuntimeException("Exported function $functionName not found")

        // In Kotlin/JS, a vararg is compiled to a standard JS Array,
        // so we can pass it directly to JavaScript's Function.prototype.apply()
        val result = js("func.apply(null, args)") as String?
        return result ?: ""
    }

    override fun callExportedI32(functionName: String, vararg args: Int): Int {
        val func = instance.exports[functionName] ?: throw RuntimeException("Exported function $functionName not found")

        val result = js("func.apply(null, args)")
        return result?.unsafeCast<Int>() ?: 0
    }

    override fun callExportedVoid(functionName: String, vararg args: Int) {
        val func = instance.exports[functionName] ?: throw RuntimeException("Exported function $functionName not found")

        js("func.apply(null, args)")
    }

    override fun setHostFunctionHandler(module: String, name: String, handler: HostFunctionHandler) {
        handlerMap.getOrPut(module) { mutableMapOf() }[name] = handler
    }

    override fun readString(ptr: UInt, len: UInt): String {
        if (len == 0U) return ""
        val buf = memoryBuffer()
        val totalLen = js("buf.byteLength").unsafeCast<Int>().toLong()
        val p = ptr.toLong()
        val l = len.toLong()
        if (l > MAX_HOST_STRING_BYTES || p + l > totalLen) {
            throw IllegalArgumentException("Wasm readString out of bounds or exceeds limit (ptr=$ptr, len=$len)")
        }
        val pi = p.toInt()
        val li = l.toInt()
        val view = js("new Uint8Array(buf, pi, li)")
        return js("new TextDecoder().decode(view)")
    }

    override fun writeString(s: String, ptr: UInt, maxLen: UInt): UInt {
        val buf = memoryBuffer()
        val p = ptr.toInt()
        val encoded = js("new TextEncoder().encode(s)")
        val byteLen = js("encoded.length").unsafeCast<Int>()
        if (byteLen > maxLen.toInt()) {
            throw IllegalArgumentException("String of $byteLen bytes exceeds maxLen of $maxLen")
        }
        val dest = js("new Uint8Array(buf)")
        js("dest.set(encoded, p)")
        return byteLen.toUInt()
    }

    override fun allocate(size: UInt): UInt {
        val alloc = instance.exports.alloc
        if (alloc == null) throw RuntimeException("Plugin does not export alloc")
        val s = size.toInt()
        val result = js("alloc(s)")
        return if (result == null) 0U else (result as Int).toUInt()
    }

    override fun deallocate(ptr: UInt, size: UInt) {
        val dealloc = instance.exports.dealloc
        if (dealloc != null) {
            val p = ptr.toInt()
            val s = size.toInt()
            js("dealloc(p, s)")
        }
    }

    override fun readNullTerminatedString(ptr: UInt, maxBytes: Int): Pair<String, Int> {
        val buf = memoryBuffer()
        val view = js("new Uint8Array(buf)")
        val totalLen = js("view.length").unsafeCast<Int>().toLong()
        val startLong = ptr.toLong()
        if (startLong < 0 || startLong >= totalLen) return "" to 0
        val start = startLong.toInt()
        var len = 0
        var foundNull = false
        while (startLong + len < totalLen && len < maxBytes) {
            val b = js("view[start + len]").unsafeCast<Int>()
            if (b == 0) {
                foundNull = true
                break
            }
            len++
        }
        val slice = js("new Uint8Array(buf, start, len)")
        val str = js("new TextDecoder().decode(slice)").unsafeCast<String>()
        val allocSize = if (foundNull) len + 1 else len
        return str to allocSize
    }

    override fun memory(): ByteArray {
        val buf = memoryBuffer()
        // In Kotlin/JS IR, ByteArray is backed by Int8Array; slice(0) copies in one native call
        return js("new Int8Array(buf.slice(0))").unsafeCast<ByteArray>()
    }

    override fun close() {
        // JS garbage collector handles cleanup
    }
}
