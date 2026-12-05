@file:OptIn(ExperimentalWasmJsInterop::class)

package org.twonote.wasm

import kotlin.js.Promise
import kotlin.js.JsAny
import kotlin.js.JsString
import kotlin.js.toJsString
import kotlinx.coroutines.await

private const val MAX_MEMORY_BYTES = 512 * 65536
private const val MAX_HOST_STRING_BYTES = 4 * 1024 * 1024L

internal actual object PlatformWasmRuntime {
    actual fun getInstance(): WasmRuntime = WasmJsWasmRuntime
}

private object WasmJsWasmRuntime : WasmRuntime {
    override suspend fun load(wasmBytes: ByteArray): WasmInstance {
        val handlerMap = mutableMapOf<String, MutableMap<String, HostFunctionHandler>>()
        val importObject = buildImportObject(handlerMap)

        val wasmBytesJs = createUint8ArrayFromByteArray(wasmBytes)
        val result = instantiateWasm(wasmBytesJs, importObject).await<JsAny>()
        val instance = getInstanceProperty(result)

        val mem = getMemory(instance)
        if (!isUndefinedOrNull(mem)) {
            val buf = getMemoryBuffer(mem!!)
            if (!isUndefinedOrNull(buf)) {
                val byteLen = getBufferByteLength(buf!!)
                if (byteLen > MAX_MEMORY_BYTES) {
                    throw RuntimeException("Wasm module memory ($byteLen bytes) exceeds limit ($MAX_MEMORY_BYTES bytes)")
                }
            }
        }

        return WasmJsWasmInstance(instance, handlerMap)
    }

    override fun unload(instance: WasmInstance) {
        instance.close()
    }

    private fun buildImportObject(
        handlerMap: MutableMap<String, MutableMap<String, HostFunctionHandler>>
    ): JsAny {
        val host = createJsObject()
        val hostModule = createJsObject()
        setObjectProperty(host, "host".toJsString(), hostModule)

        // Names must match the Rust SDK's #[link(wasm_import_module = "host")] in ffi.rs
        val hostFunctionNames = listOf(
            "host_register_capability", "host_publish_event", "host_subscribe_event",
            "host_send_request", "host_launch_ui", "host_close_ui", "host_log",
            "host_register_contract", "host_resolve_contract"
        )

        for (name in hostFunctionNames) {
            val jsFunc = createJsFunction { argsJs ->
                val handler = handlerMap["host"]?.get(name)
                    ?: throw RuntimeException("Host function host.$name not registered")

                val len = getArrayLength(argsJs)
                val longArgs = LongArray(len)
                for (i in 0 until len) {
                    // Extract as string to safely handle Wasm i64 (JS BigInt) without precision loss
                    longArgs[i] = getArrayElementAsString(argsJs, i).toString().toLong()
                }

                val res = handler.handle(longArgs)
                if (res.isNotEmpty()) res[0].toInt() else 0
            }
            setObjectProperty(hostModule, name.toJsString(), jsFunc)
        }

        return host
    }
}

private class WasmJsWasmInstance(
    private val instance: JsAny,
    private val handlerMap: MutableMap<String, MutableMap<String, HostFunctionHandler>>
) : WasmInstance {

    private fun memoryBuffer(): JsAny {
        val mem = getMemory(instance) ?: throw RuntimeException("Wasm module has no linear memory")
        val buf = getMemoryBuffer(mem)
        if (isUndefinedOrNull(buf)) throw RuntimeException("Memory has no buffer")
        val byteLen = getBufferByteLength(buf!!)
        if (byteLen > MAX_MEMORY_BYTES) {
            throw RuntimeException("Wasm module memory ($byteLen bytes) exceeds limit ($MAX_MEMORY_BYTES bytes)")
        }
        return buf
    }

    override fun callExported(functionName: String, vararg args: String): String {
        val func = getExport(instance, functionName.toJsString())
            ?: throw RuntimeException("Exported function $functionName not found")

        val jsArgs = createJsArray()
        for (arg in args) {
            pushToJsArray(jsArgs, arg.toJsString())
        }

        val resultJs = applyFuncString(func, jsArgs)
        return if (isUndefinedOrNull(resultJs)) "" else resultJs.toString()
    }

    override fun callExportedI32(functionName: String, vararg args: Int): Int {
        val func = getExport(instance, functionName.toJsString())
            ?: throw RuntimeException("Exported function $functionName not found")

        val jsArgs = createJsArray()
        for (arg in args) {
            pushIntToJsArray(jsArgs, arg)
        }
        return applyFuncInt(func, jsArgs)
    }

    override fun callExportedVoid(functionName: String, vararg args: Int) {
        val func = getExport(instance, functionName.toJsString())
            ?: throw RuntimeException("Exported function $functionName not found")

        val jsArgs = createJsArray()
        for (arg in args) {
            pushIntToJsArray(jsArgs, arg)
        }
        applyFuncVoid(func, jsArgs)
    }

    override fun setHostFunctionHandler(module: String, name: String, handler: HostFunctionHandler) {
        handlerMap.getOrPut(module) { mutableMapOf() }[name] = handler
    }

    override fun readString(ptr: UInt, len: UInt): String {
        if (len == 0U) return ""
        val buf = memoryBuffer()
        val totalLen = getBufferByteLength(buf).toLong()
        val p = ptr.toLong()
        val l = len.toLong()
        if (l > MAX_HOST_STRING_BYTES || p + l > totalLen) {
            throw IllegalArgumentException("Wasm readString out of bounds or exceeds limit (ptr=$ptr, len=$len)")
        }
        return decodeString(buf, p.toInt(), l.toInt()).toString()
    }

    override fun writeString(s: String, ptr: UInt, maxLen: UInt): UInt {
        val buf = memoryBuffer()
        val encoded = encodeString(s.toJsString())
        val byteLen = getJsArrayLength(encoded)
        if (byteLen > maxLen.toInt()) {
            throw IllegalArgumentException("String of $byteLen bytes exceeds maxLen of $maxLen")
        }
        copyToMemory(encoded, buf, ptr.toInt())
        return byteLen.toUInt()
    }

    override fun allocate(size: UInt): UInt {
        val alloc = getExport(instance, "alloc".toJsString())
            ?: throw RuntimeException("Plugin does not export alloc")
        return callAlloc(alloc, size.toInt()).toUInt()
    }

    override fun deallocate(ptr: UInt, size: UInt) {
        val dealloc = getExport(instance, "dealloc".toJsString())
        if (!isUndefinedOrNull(dealloc)) {
            callDealloc(dealloc!!, ptr.toInt(), size.toInt())
        }
    }

    override fun readNullTerminatedString(ptr: UInt, maxBytes: Int): Pair<String, Int> {
        val buf = memoryBuffer()
        val view = createUint8ArrayView(buf)
        val totalLen = getUint8ArrayLength(view).toLong()
        val startLong = ptr.toLong()
        if (startLong < 0 || startLong >= totalLen) return "" to 0
        val start = startLong.toInt()
        var len = 0
        var foundNull = false
        while (startLong + len < totalLen && len < maxBytes) {
            if (getUint8ArrayByte(view, start + len) == 0) {
                foundNull = true
                break
            }
            len++
        }
        val str = decodeString(buf, start, len).toString()
        val allocSize = if (foundNull) len + 1 else len
        return str to allocSize
    }

    override fun memory(): ByteArray {
        val buf = memoryBuffer()
        val view = createUint8ArrayView(buf)
        val length = getUint8ArrayLength(view)
        val result = ByteArray(length)
        for (i in 0 until length) {
            result[i] = getUint8ArrayByte(view, i).toByte()
        }
        return result
    }

    override fun close() {
        // JS garbage collector handles cleanup
    }
}

// --- JS Interop Bridges for WasmJs ---

private fun instantiateWasm(bytes: JsAny, importObject: JsAny): Promise<JsAny> =
    js("WebAssembly.instantiate(bytes, importObject)")

private fun getInstanceProperty(result: JsAny): JsAny = js("result.instance")

private fun createJsObject(): JsAny = js("({})")
private fun setObjectProperty(obj: JsAny, key: JsString, value: JsAny): Unit = js("obj[key] = value")

private fun createJsArray(): JsAny = js("[]")
private fun pushToJsArray(arr: JsAny, value: JsAny): Unit = js("arr.push(value)")
private fun pushIntToJsArray(arr: JsAny, value: Int): Unit = js("arr.push(value)")

private fun applyFuncString(func: JsAny, args: JsAny): JsAny? = js("func.apply(null, args)")
private fun applyFuncInt(func: JsAny, args: JsAny): Int = js("func.apply(null, args)")
private fun applyFuncVoid(func: JsAny, args: JsAny): Unit = js("func.apply(null, args)")

private fun getExport(instance: JsAny, name: JsString): JsAny? = js("instance.exports[name]")
private fun getMemory(instance: JsAny): JsAny? = js("instance.exports.memory")
private fun getMemoryBuffer(memory: JsAny): JsAny? = js("memory.buffer")

// FIX: Extract the constructor to an expression-body function that only takes a primitive 'Int' length
private fun createEmptyUint8Array(length: Int): JsAny = js("new Uint8Array(length)")

private fun createUint8ArrayFromByteArray(bytes: ByteArray): JsAny {
    // Now we pass bytes.size (an Int primitive) into our isolated interop function
    val arr = createEmptyUint8Array(bytes.size)
    for (i in bytes.indices) {
        setUint8ArrayElement(arr, i, bytes[i].toInt())
    }
    return arr
}
private fun setUint8ArrayElement(arr: JsAny, index: Int, value: Int): Unit = js("arr[index] = value")

private fun createJsFunction(callback: (JsAny) -> Int): JsAny = js("(function(...args) { return callback(args); })")

private fun getArrayLength(arr: JsAny): Int = js("arr.length")
private fun getArrayElementAsString(arr: JsAny, index: Int): JsString = js("arr[index].toString()")

private fun decodeString(buffer: JsAny, offset: Int, length: Int): JsString =
    js("new TextDecoder().decode(new Uint8Array(buffer, offset, length))")
private fun encodeString(str: JsString): JsAny = js("new TextEncoder().encode(str)")

private fun getJsArrayLength(arr: JsAny): Int = js("arr.length")
private fun copyToMemory(src: JsAny, destBuffer: JsAny, destOffset: Int): Unit =
    js("new Uint8Array(destBuffer).set(src, destOffset)")

private fun getBufferByteLength(buffer: JsAny): Int = js("buffer.byteLength")
private fun createUint8ArrayView(buffer: JsAny): JsAny = js("new Uint8Array(buffer)")
private fun getUint8ArrayLength(view: JsAny): Int = js("view.length")
private fun getUint8ArrayByte(view: JsAny, index: Int): Int = js("view[index]")

private fun callAlloc(allocFunc: JsAny, size: Int): Int = js("allocFunc(size)")
private fun callDealloc(deallocFunc: JsAny, ptr: Int, size: Int): Unit = js("deallocFunc(ptr, size)")

private fun isUndefinedOrNull(obj: JsAny?): Boolean = js("obj === undefined || obj === null")