package org.twonote.wasm

import com.dylibso.chicory.runtime.ExecutionListener
import com.dylibso.chicory.runtime.HostFunction
import com.dylibso.chicory.runtime.ImportValues
import com.dylibso.chicory.runtime.Instance
import com.dylibso.chicory.runtime.Memory
import com.dylibso.chicory.wasm.Parser
import com.dylibso.chicory.wasm.types.FunctionType
import com.dylibso.chicory.wasm.types.MemoryLimits
import com.dylibso.chicory.wasm.types.ValType
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

private const val MAX_HOST_STRING_BYTES = 4 * 1024 * 1024L

internal actual object PlatformWasmRuntime {
    actual fun getInstance(): WasmRuntime = ChicoryWasmRuntime
}

private object ChicoryWasmRuntime : WasmRuntime {
    override suspend fun load(wasmBytes: ByteArray): WasmInstance {
        val module = Parser.parse(ByteArrayInputStream(wasmBytes))
        val handlerMap = ConcurrentHashMap<String, ConcurrentHashMap<String, HostFunctionHandler>>()

        // Signatures must match the Rust SDK's #[link(wasm_import_module = "host")] in ffi.rs
        val hostFunctions = listOf(
            // host_register_capability(name_ptr, name_len, visibility_ptr, visibility_len) -> i32
            dispatcher("host", "host_register_capability", 4, 1, handlerMap),
            // host_publish_event(topic_ptr, topic_len, payload_ptr, payload_len) -> i32
            dispatcher("host", "host_publish_event", 4, 1, handlerMap),
            // host_subscribe_event(topic_ptr, topic_len) -> i32
            dispatcher("host", "host_subscribe_event", 2, 1, handlerMap),
            // host_send_request(ns_ptr, ns_len, cap_ptr, cap_len, in_ptr, in_len, request_id) -> i32
            dispatcher("host", "host_send_request", 7, 1, handlerMap),
            // host_launch_ui(slot_ptr, slot_len, cid_ptr, cid_len, ui_ptr, ui_len) -> i32
            dispatcher("host", "host_launch_ui", 6, 1, handlerMap),
            // host_close_ui(cid_ptr, cid_len) -> i32
            dispatcher("host", "host_close_ui", 2, 1, handlerMap),
            // host_log(level_ptr, level_len, msg_ptr, msg_len) -> i32
            dispatcher("host", "host_log", 4, 1, handlerMap),
            // host_register_contract(contract_ptr, contract_len, priority) -> i32
            dispatcher("host", "host_register_contract", 3, 1, handlerMap),
            // host_resolve_contract(contract_ptr, contract_len, request_id) -> i32
            dispatcher("host", "host_resolve_contract", 3, 1, handlerMap),
        )

        val imports = ImportValues.builder()
            .addFunction(*hostFunctions.toTypedArray())
            .build()

        val instructionCounter = AtomicLong(0L)
        val maxInstructionsPerCall = 50_000_000L
        val listener = ExecutionListener { _, _ ->
            if (instructionCounter.incrementAndGet() > maxInstructionsPerCall) {
                throw RuntimeException("Wasm execution exceeded instruction budget ($maxInstructionsPerCall)")
            }
        }

        val instance = Instance.builder(module)
            .withImportValues(imports)
            .withMemoryLimits(MemoryLimits(17, 512))
            .withUnsafeExecutionListener(listener)
            .build()

        return ChicoryInstance(instance, handlerMap, instructionCounter)
    }

    override fun unload(instance: WasmInstance) {
        instance.close()
    }

    private fun dispatcher(
        module: String, name: String, paramCount: Int, resultCount: Int,
        handlerMap: ConcurrentHashMap<String, ConcurrentHashMap<String, HostFunctionHandler>>
    ): HostFunction {
        return HostFunction(
            module, name,
            FunctionType.of(
                List(paramCount) { ValType.I32 },
                List(resultCount) { ValType.I32 }
            ),
            { _, args ->
                val handler = handlerMap[module]?.get(name)
                    ?: throw RuntimeException("Host function $module.$name not registered")
                handler.handle(args)
            }
        )
    }
}

private class ChicoryInstance(
    private val instance: Instance,
    private val handlerMap: ConcurrentHashMap<String, ConcurrentHashMap<String, HostFunctionHandler>>,
    private val instructionCounter: AtomicLong,
) : WasmInstance {

    private fun chicoryMem(): Memory =
        instance.memory() ?: throw RuntimeException("Wasm module has no linear memory")

    override fun callExported(functionName: String, vararg args: String): String {
        instructionCounter.set(0L)
        val func = instance.export(functionName)
        val result = func.apply(*args.map { it.toLong() }.toLongArray())
        return if (result.isEmpty()) "" else result[0].toString()
    }

    override fun callExportedI32(functionName: String, vararg args: Int): Int {
        instructionCounter.set(0L)
        val func = instance.export(functionName)
        val result = func.apply(*args.map { it.toLong() }.toLongArray())
        return if (result.isEmpty()) 0 else result[0].toInt()
    }

    override fun callExportedVoid(functionName: String, vararg args: Int) {
        instructionCounter.set(0L)
        val func = instance.export(functionName)
        func.apply(*args.map { it.toLong() }.toLongArray())
    }

    override fun setHostFunctionHandler(module: String, name: String, handler: HostFunctionHandler) {
        handlerMap.getOrPut(module) { ConcurrentHashMap() }[name] = handler
    }

    override fun readString(ptr: UInt, len: UInt): String {
        if (len == 0U) return ""
        val p = ptr.toLong()
        val l = len.toLong()
        val mem = chicoryMem()
        val totalLen = mem.pages().toLong() * Memory.PAGE_SIZE
        if (l > MAX_HOST_STRING_BYTES || p + l > totalLen) {
            throw IllegalArgumentException("Wasm readString out of bounds or exceeds limit (ptr=$ptr, len=$len)")
        }
        return mem.readString(p.toInt(), l.toInt())
    }

    override fun writeString(s: String, ptr: UInt, maxLen: UInt): UInt {
        val bytes = s.toByteArray(Charsets.UTF_8)
        if (bytes.size > maxLen.toInt()) {
            throw IllegalArgumentException("String of ${bytes.size} bytes exceeds maxLen of $maxLen")
        }
        chicoryMem().writeString(ptr.toInt(), s)
        return bytes.size.toUInt()
    }

    override fun allocate(size: UInt): UInt {
        val func = instance.export("alloc")
        val result = func.apply(size.toLong())
        return if (result.isEmpty()) 0U else result[0].toUInt()
    }

    override fun deallocate(ptr: UInt, size: UInt) {
        val func = instance.export("dealloc")
        func.apply(ptr.toLong(), size.toLong())
    }

    override fun readNullTerminatedString(ptr: UInt, maxBytes: Int): Pair<String, Int> {
        val mem = chicoryMem()
        val totalLen = mem.pages().toLong() * Memory.PAGE_SIZE
        val start = ptr.toLong()
        if (start < 0 || start >= totalLen) return "" to 0
        var len = 0
        var foundNull = false
        val out = java.io.ByteArrayOutputStream()
        while (start + len < totalLen && len < maxBytes) {
            val b = mem.read((start + len).toInt())
            if (b == 0.toByte()) {
                foundNull = true
                break
            }
            out.write(b.toInt() and 0xFF)
            len++
        }
        val allocSize = if (foundNull) len + 1 else len
        return out.toByteArray().decodeToString() to allocSize
    }

    override fun memory(): ByteArray {
        val mem = chicoryMem()
        val totalBytes = mem.pages() * Memory.PAGE_SIZE
        return mem.readBytes(0, totalBytes)
    }

    override fun close() {
        // Chicory instance requires no explicit cleanup
    }
}
