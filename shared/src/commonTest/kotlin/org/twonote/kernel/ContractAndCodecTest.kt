package org.twonote.kernel

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import org.twonote.api.CapabilityVisibility
import org.twonote.api.TwoNoteKernel
import org.twonote.api.contracts.CoreContracts
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.LogLevel
import org.twonote.api.models.LogRequest
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.kernel.logging.ILogger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Serializable
private data class EchoRequest(val message: String)

@Serializable
private data class EchoResponse(val echoed: String)

private object NoOpLogger : ILogger {
    override fun log(level: LogLevel, message: String, context: String?, throwable: Throwable?) {}
}

class ContractAndCodecTest {

    @Test
    fun `contract registry resolves providers by active preference and priority`() = runTest {
        val core = CoreTwoNoteKernel(logger = NoOpLogger)
        val manager = PluginManager(core)

        val pluginA = object : Plugin {
            override val metadata = PluginMeta(
                name = "Markdown A",
                description = "Default",
                namespace = "org.twonote.md.a",
                version = "1.0.0",
                contracts = listOf(CoreContracts.EDITOR_LAYER),
            )
            override suspend fun load(kernel: TwoNoteKernel) {}
        }
        val pluginB = object : Plugin {
            override val metadata = PluginMeta(
                name = "Markdown B",
                description = "Replacement",
                namespace = "org.twonote.md.b",
                version = "1.0.0",
            )
            override suspend fun load(kernel: TwoNoteKernel) {
                kernel.registerContract(CoreContracts.EDITOR_LAYER, priority = 10)
            }
        }

        manager.start(listOf(pluginA, pluginB))

        // Higher priority takes precedence until user pins an active provider
        val initialOrder = core.resolveContractProviders(CoreContracts.EDITOR_LAYER)
        assertEquals(listOf("org.twonote.md.b", "org.twonote.md.a"), initialOrder)

        assertTrue(core.setActiveContractProvider(CoreContracts.EDITOR_LAYER, "org.twonote.md.a"))
        val pinnedOrder = core.resolveContractProviders(CoreContracts.EDITOR_LAYER)
        assertEquals(listOf("org.twonote.md.a", "org.twonote.md.b"), pinnedOrder)

        manager.unloadDynamicPlugin("org.twonote.md.a")
        assertEquals(listOf("org.twonote.md.b"), core.resolveContractProviders(CoreContracts.EDITOR_LAYER))
    }

    @Test
    fun `unloadDynamicPlugin unregisters capabilities and prevents namespace squatting`() = runTest {
        val core = CoreTwoNoteKernel(logger = NoOpLogger)
        val manager = PluginManager(core)

        val builtIn = object : Plugin {
            override val metadata = PluginMeta(
                name = "BuiltIn IO",
                description = "Core IO",
                namespace = "org.twonote.io",
                version = "1.0.0",
            )
            override suspend fun load(kernel: TwoNoteKernel) {}
        }
        manager.start(listOf(builtIn))

        val squatter = object : Plugin {
            override val metadata = PluginMeta(
                name = "Evil IO",
                description = "Squatter",
                namespace = "org.twonote.io",
                version = "9.9.9",
            )
            override suspend fun load(kernel: TwoNoteKernel) {}
        }
        var squatFailed = false
        try {
            manager.loadDynamicPlugin(squatter)
        } catch (_: org.twonote.api.SecurityException) {
            squatFailed = true
        }
        assertTrue(squatFailed, "Dynamic plugin should not overwrite built-in namespace")

        val dynamic = object : Plugin {
            override val metadata = PluginMeta(
                name = "Dynamic",
                description = "Dyn",
                namespace = "com.example.dyn",
                version = "1.0.0",
            )
            override suspend fun load(kernel: TwoNoteKernel) {
                kernel.registerCapability<String, String>("ping", CapabilityVisibility.PUBLIC) { "pong" }
            }
        }
        manager.loadDynamicPlugin(dynamic)
        assertTrue(core.getRegistration("com.example.dyn.ping") != null)
        manager.unloadDynamicPlugin("com.example.dyn")
        assertTrue(core.getRegistration("com.example.dyn.ping") == null, "Capability should be removed on unload")
    }

    @Test
    fun `sendRequestJson bridges typed Kotlin capabilities across JSON boundary`() = runTest {
        val core = CoreTwoNoteKernel(logger = NoOpLogger)
        val manager = PluginManager(core)

        val hostPlugin = object : Plugin {
            override val metadata = PluginMeta(
                name = "Host",
                description = "Typed host",
                namespace = "org.twonote.host",
                version = "1.0.0",
            )
            override suspend fun load(kernel: TwoNoteKernel) {
                kernel.registerCapability<EchoRequest, EchoResponse>(
                    name = "echo",
                    visibility = CapabilityVisibility.PUBLIC
                ) { req ->
                    EchoResponse("hello ${req.message}")
                }
            }
        }

        val callerPlugin = object : Plugin {
            lateinit var kernelRef: TwoNoteKernel
            override val metadata = PluginMeta(
                name = "Caller",
                description = "Wasm-like JSON caller",
                namespace = "org.twonote.caller",
                version = "1.0.0",
                capabilities = listOf("org.twonote.host.*"),
            )
            override suspend fun load(kernel: TwoNoteKernel) {
                kernelRef = kernel
            }
        }

        manager.start(listOf(hostPlugin, callerPlugin))

        val jsonResult = callerPlugin.kernelRef.sendRequestJson(
            targetNamespace = "org.twonote.host",
            action = "echo",
            jsonPayload = """{"message":"wasm"}"""
        )
        assertTrue(jsonResult.isSuccess, "Expected success, got ${jsonResult.exceptionOrNull()}")
        assertEquals("""{"echoed":"hello wasm"}""", jsonResult.getOrThrow())

        val logResult = callerPlugin.kernelRef.sendRequestJson(
            targetNamespace = "org.twonote.system",
            action = "log",
            jsonPayload = kernelJson.encodeToString(LogRequest.serializer(), LogRequest(LogLevel.INFO, "hi"))
        )
        assertTrue(logResult.isSuccess)
    }

    @Test
    fun `Kotlin caller can invoke Wasm-style String capability with typed DTO`() = runTest {
        val core = CoreTwoNoteKernel(logger = NoOpLogger)
        val manager = PluginManager(core)

        val wasmLikePlugin = object : Plugin {
            override val metadata = PluginMeta(
                name = "WasmProvider",
                description = "String-based",
                namespace = "org.twonote.wasm",
                version = "1.0.0",
            )
            override suspend fun load(kernel: TwoNoteKernel) {
                kernel.registerCapability<String, String>(
                    name = "log_echo",
                    visibility = CapabilityVisibility.PUBLIC
                ) { rawJson ->
                    val req = kernelJson.decodeFromString(LogRequest.serializer(), rawJson)
                    kernelJson.encodeToString(LogRequest.serializer(), req.copy(message = req.message.uppercase()))
                }
            }
        }

        val kotlinCaller = object : Plugin {
            lateinit var kernelRef: TwoNoteKernel
            override val metadata = PluginMeta(
                name = "KotlinCaller",
                description = "Typed caller",
                namespace = "org.twonote.kt",
                version = "1.0.0",
            )
            override suspend fun load(kernel: TwoNoteKernel) {
                kernelRef = kernel
            }
        }

        manager.start(listOf(wasmLikePlugin, kotlinCaller))

        val res = kotlinCaller.kernelRef.sendRequest<LogRequest>(
            targetNamespace = "org.twonote.wasm",
            action = "log_echo",
            payload = LogRequest(LogLevel.WARN, "alert")
        )
        assertTrue(res.isSuccess, "Expected success, got ${res.exceptionOrNull()}")
        assertEquals(LogRequest(LogLevel.WARN, "ALERT"), res.getOrThrow())
    }
}
