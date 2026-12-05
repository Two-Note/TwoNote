package org.twonote.wasm

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.twonote.api.CapabilityVisibility
import org.twonote.api.CoreUISlots
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.UIContext
import org.twonote.api.contracts.ContractRegistration
import org.twonote.api.contracts.ContractResolutionRequest
import org.twonote.api.extensions.sendRequest
import org.twonote.api.i18n.LocalizedString
import org.twonote.api.i18n.formatTemplate
import org.twonote.api.models.LogLevel
import org.twonote.api.models.LogRequest
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.kernel.kernelJson

class WasmPluginBridge(
    private val wasmModule: WasmInstance,
    override val metadata: PluginMeta,
    private val translationsByLocale: Map<String, Map<String, String>> = emptyMap(),
    private val onCloseUi: (suspend (slot: String, componentId: String) -> Unit)? = null,
) : Plugin {

    private var kernelRef: TwoNoteKernel? = null
    private val subscriptions = mutableListOf<org.twonote.api.Subscription>()
    private val uiCache = mutableMapOf<String, UIDescriptor>()
    private val _uiRefreshTrigger = mutableStateOf(0)
    private val capabilityNames = mutableListOf<String>()
    private val registeredComponents = mutableMapOf<String, String>()
    private val pendingLoadJobs = mutableListOf<Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Serializes all calls into Wasm linear memory and exported functions so concurrent
     * capability invocations, event callbacks, and UI actions cannot corrupt state.
     */
    private val wasmMutex = Mutex()
    private var isUnloaded = false

    val uiRefreshTrigger: MutableState<Int> = _uiRefreshTrigger

    override suspend fun load(kernel: TwoNoteKernel) {
        kernelRef = kernel
        setupHostFunctions(kernel)
        pendingLoadJobs.clear()
        val result = wasmMutex.withLock {
            wasmModule.callExportedI32("plugin_load")
        }
        val jobsToAwait = pendingLoadJobs.toList()
        pendingLoadJobs.clear()
        jobsToAwait.joinAll()
        if (result != 0) {
            throw RuntimeException("Plugin load failed with code: $result")
        }
    }

    override fun unload() {
        isUnloaded = true
        subscriptions.forEach { it.cancel() }
        subscriptions.clear()
        uiCache.clear()
        capabilityNames.clear()
        val componentsToClose = registeredComponents.entries.map { it.key to it.value }
        registeredComponents.clear()
        val kernel = kernelRef

        scope.launch {
            try {
                componentsToClose.forEach { (componentId, slot) ->
                    val fullId = "${metadata.namespace}/$componentId"
                    runCatching {
                        if (onCloseUi != null) {
                            onCloseUi.invoke(slot, fullId)
                        } else if (kernel != null) {
                            kernel.sendRequest<Boolean>(
                                targetNamespace = "org.twonote.ui",
                                action = "close",
                                payload = mapOf("slot" to slot, "id" to fullId),
                            )
                        }
                    }
                }
                wasmMutex.withLock {
                    runCatching { wasmModule.callExportedI32("plugin_unload") }
                    runCatching { wasmModule.close() }
                }
            } finally {
                scope.cancel()
            }
        }
    }

    override fun suspend() {
        scope.launch {
            wasmMutex.withLock {
                if (!isUnloaded) {
                    runCatching { wasmModule.callExportedI32("plugin_suspend") }
                }
            }
        }
    }

    override fun resume() {
        scope.launch {
            wasmMutex.withLock {
                if (!isUnloaded) {
                    runCatching { wasmModule.callExportedI32("plugin_resume") }
                }
            }
        }
    }

    fun getUI(componentId: String): UIDescriptor? = uiCache[componentId]

    fun updateUI(componentId: String, descriptor: UIDescriptor) {
        uiCache[componentId] = descriptor
        _uiRefreshTrigger.value = _uiRefreshTrigger.value + 1
    }

    internal suspend fun dispatchUIAction(componentId: String, actionId: String, payload: String?) {
        if (isUnloaded) return
        val actionBytes = actionId.encodeToByteArray()
        val payloadStr = payload ?: ""
        val payloadBytes = payloadStr.encodeToByteArray()

        val resultJson = wasmMutex.withLock {
            if (isUnloaded) return@withLock null
            val actionPtr = if (actionBytes.isNotEmpty()) wasmModule.allocate(actionBytes.size.toUInt()) else 0U
            val payloadPtr = if (payloadBytes.isNotEmpty()) wasmModule.allocate(payloadBytes.size.toUInt()) else 0U
            try {
                if (actionBytes.isNotEmpty()) {
                    wasmModule.writeString(actionId, actionPtr, actionBytes.size.toUInt())
                }
                if (payloadBytes.isNotEmpty()) {
                    wasmModule.writeString(payloadStr, payloadPtr, payloadBytes.size.toUInt())
                }
                val resultPtr = runCatching {
                    wasmModule.callExportedI32(
                        "on_ui_action",
                        actionPtr.toInt(), actionBytes.size,
                        payloadPtr.toInt(), payloadBytes.size
                    )
                }.getOrElse { e ->
                    kernelRef?.let { logToKernel(it, LogLevel.ERROR, "on_ui_action trapped: ${e.message}") }
                    0
                }
                if (resultPtr == 0) null else readAndFreeNullTerminatedString(resultPtr.toUInt())
            } finally {
                if (actionBytes.isNotEmpty() && actionPtr != 0U) wasmModule.deallocate(actionPtr, actionBytes.size.toUInt())
                if (payloadBytes.isNotEmpty() && payloadPtr != 0U) wasmModule.deallocate(payloadPtr, payloadBytes.size.toUInt())
            }
        }

        if (!resultJson.isNullOrEmpty()) {
            runCatching {
                val updated = kernelJson.decodeFromString<UIDescriptor>(resultJson)
                updateUI(componentId, updated)
            }
        }
    }

    /**
     * Reads a null-terminated UTF-8 string from Wasm linear memory and deallocates it.
     * Must only be called while holding [wasmMutex].
     */
    private fun readAndFreeNullTerminatedString(ptr: UInt): String {
        val (str, byteLenWithNull) = wasmModule.readNullTerminatedString(ptr)
        if (byteLenWithNull > 0) {
            runCatching { wasmModule.deallocate(ptr, byteLenWithNull.toUInt()) }
        }
        return str
    }

    private fun mapSlot(rustSlot: String): String = when (rustSlot) {
        "left_sidebar", CoreUISlots.LEFT_SIDEBAR -> CoreUISlots.LEFT_SIDEBAR
        "right_sidebar", CoreUISlots.RIGHT_SIDEBAR -> CoreUISlots.RIGHT_SIDEBAR
        "main", CoreUISlots.CENTER -> CoreUISlots.CENTER
        "dialog", "floating", "popup", CoreUISlots.POPUP -> CoreUISlots.POPUP
        "toolbar_top", CoreUISlots.TOOLBAR_TOP -> CoreUISlots.TOOLBAR_TOP
        "toolbar_bottom", CoreUISlots.TOOLBAR_BOTTOM -> CoreUISlots.TOOLBAR_BOTTOM
        "compact_top_bar_left", CoreUISlots.COMPACT_TOP_BAR_LEFT -> CoreUISlots.COMPACT_TOP_BAR_LEFT
        "compact_top_bar_right", CoreUISlots.COMPACT_TOP_BAR_RIGHT -> CoreUISlots.COMPACT_TOP_BAR_RIGHT
        "root", CoreUISlots.ROOT -> CoreUISlots.ROOT
        else -> CoreUISlots.CENTER
    }

    fun setupHostFunctions(kernel: TwoNoteKernel) {
        val mem = wasmModule

        wasmModule.setHostFunctionHandler("host", "host_register_capability") { args ->
            try {
                val name = mem.readString(args[0].toInt().toUInt(), args[1].toInt().toUInt())
                val visibilityStr = mem.readString(args[2].toInt().toUInt(), args[3].toInt().toUInt())
                val visibility = when (visibilityStr) {
                    "public" -> CapabilityVisibility.PUBLIC
                    "protected" -> CapabilityVisibility.PROTECTED
                    else -> CapabilityVisibility.PRIVATE
                }
                capabilityNames.add(name)

                val job = scope.launch {
                    kernel.registerCapabilityInternal(
                        name = name,
                        visibility = visibility,
                        inputType = String::class,
                        outputType = String::class
                    ) { rawInput ->
                        if (isUnloaded) return@registerCapabilityInternal ""
                        val inputStr = rawInput as String
                        val nameBytes = name.encodeToByteArray()
                        val inputBytes = inputStr.encodeToByteArray()

                        wasmMutex.withLock {
                            if (isUnloaded) return@withLock ""
                            val namePtr = if (nameBytes.isNotEmpty()) wasmModule.allocate(nameBytes.size.toUInt()) else 0U
                            val inputPtr = if (inputBytes.isNotEmpty()) wasmModule.allocate(inputBytes.size.toUInt()) else 0U
                            try {
                                if (nameBytes.isNotEmpty()) {
                                    wasmModule.writeString(name, namePtr, nameBytes.size.toUInt())
                                }
                                if (inputBytes.isNotEmpty()) {
                                    wasmModule.writeString(inputStr, inputPtr, inputBytes.size.toUInt())
                                }
                                val resultPtr = wasmModule.callExportedI32(
                                    "invoke_capability",
                                    namePtr.toInt(), nameBytes.size,
                                    inputPtr.toInt(), inputBytes.size
                                )
                                if (resultPtr == 0) "" else readAndFreeNullTerminatedString(resultPtr.toUInt())
                            } finally {
                                if (nameBytes.isNotEmpty() && namePtr != 0U) wasmModule.deallocate(namePtr, nameBytes.size.toUInt())
                                if (inputBytes.isNotEmpty() && inputPtr != 0U) wasmModule.deallocate(inputPtr, inputBytes.size.toUInt())
                            }
                        }
                    }
                }
                pendingLoadJobs.add(job)
                longArrayOf(0)
            } catch (_: Exception) {
                longArrayOf(1)
            }
        }

        wasmModule.setHostFunctionHandler("host", "host_publish_event") { args ->
            try {
                val topic = mem.readString(args[0].toInt().toUInt(), args[1].toInt().toUInt())
                val payload = mem.readString(args[2].toInt().toUInt(), args[3].toInt().toUInt())
                kernel.publishEvent(topic, payload)
                longArrayOf(0)
            } catch (_: Exception) {
                longArrayOf(1)
            }
        }

        wasmModule.setHostFunctionHandler("host", "host_subscribe_event") { args ->
            try {
                val topic = mem.readString(args[0].toInt().toUInt(), args[1].toInt().toUInt())
                val subscription = kernel.subscribe<String>(topic) { payload ->
                    scope.launch {
                        if (isUnloaded) return@launch
                        val topicBytes = topic.encodeToByteArray()
                        val payloadBytes = payload.encodeToByteArray()
                        wasmMutex.withLock {
                            if (isUnloaded) return@withLock
                            val topicPtr = if (topicBytes.isNotEmpty()) wasmModule.allocate(topicBytes.size.toUInt()) else 0U
                            val payloadPtr = if (payloadBytes.isNotEmpty()) wasmModule.allocate(payloadBytes.size.toUInt()) else 0U
                            try {
                                if (topicBytes.isNotEmpty()) {
                                    wasmModule.writeString(topic, topicPtr, topicBytes.size.toUInt())
                                }
                                if (payloadBytes.isNotEmpty()) {
                                    wasmModule.writeString(payload, payloadPtr, payloadBytes.size.toUInt())
                                }
                                wasmModule.callExportedI32(
                                    "on_event",
                                    topicPtr.toInt(), topicBytes.size,
                                    payloadPtr.toInt(), payloadBytes.size
                                )
                            } finally {
                                if (topicBytes.isNotEmpty() && topicPtr != 0U) wasmModule.deallocate(topicPtr, topicBytes.size.toUInt())
                                if (payloadBytes.isNotEmpty() && payloadPtr != 0U) wasmModule.deallocate(payloadPtr, payloadBytes.size.toUInt())
                            }
                        }
                    }
                }
                subscriptions.add(subscription)
                longArrayOf(subscriptions.size.toLong())
            } catch (_: Exception) {
                longArrayOf(0)
            }
        }

        wasmModule.setHostFunctionHandler("host", "host_send_request") { args ->
            try {
                val namespace = mem.readString(args[0].toInt().toUInt(), args[1].toInt().toUInt())
                val capability = mem.readString(args[2].toInt().toUInt(), args[3].toInt().toUInt())
                val input = mem.readString(args[4].toInt().toUInt(), args[5].toInt().toUInt())
                val requestId = args[6].toInt()

                scope.launch {
                    kernel.sendRequestJson(
                        targetNamespace = namespace,
                        action = capability,
                        jsonPayload = input,
                    ).fold(
                        onSuccess = { result -> deliverCapabilityResponse(requestId, result) },
                        onFailure = { deliverCapabilityResponse(requestId, "") }
                    )
                }
                longArrayOf(0)
            } catch (_: Exception) {
                longArrayOf(1)
            }
        }

        wasmModule.setHostFunctionHandler("host", "host_launch_ui") { args ->
            try {
                val rustSlot = mem.readString(args[0].toInt().toUInt(), args[1].toInt().toUInt())
                val componentId = mem.readString(args[2].toInt().toUInt(), args[3].toInt().toUInt())
                val uiJson = mem.readString(args[4].toInt().toUInt(), args[5].toInt().toUInt())

                val descriptor = kernelJson.decodeFromString<UIDescriptor>(uiJson)
                updateUI(componentId, descriptor)

                if (!registeredComponents.containsKey(componentId)) {
                    registeredComponents[componentId] = mapSlot(rustSlot)
                    registerUIComponent(rustSlot, componentId)
                }

                longArrayOf(0)
            } catch (e: Exception) {
                logToKernel(kernel, LogLevel.ERROR, "host_launch_ui error: ${e.message}")
                longArrayOf(1)
            }
        }

        wasmModule.setHostFunctionHandler("host", "host_close_ui") { args ->
            try {
                val componentId = mem.readString(args[0].toInt().toUInt(), args[1].toInt().toUInt())
                uiCache.remove(componentId)
                val slot = registeredComponents.remove(componentId)
                _uiRefreshTrigger.value = _uiRefreshTrigger.value + 1
                if (slot != null) {
                    val fullId = "${metadata.namespace}/$componentId"
                    scope.launch {
                        runCatching {
                            if (onCloseUi != null) {
                                onCloseUi.invoke(slot, fullId)
                            } else {
                                kernel.sendRequest<Boolean>(
                                    targetNamespace = "org.twonote.ui",
                                    action = "close",
                                    payload = mapOf("slot" to slot, "id" to fullId),
                                )
                            }
                        }
                    }
                }
                longArrayOf(0)
            } catch (e: Exception) {
                logToKernel(kernel, LogLevel.ERROR, "host_close_ui error: ${e.message}")
                longArrayOf(1)
            }
        }

        wasmModule.setHostFunctionHandler("host", "host_log") { args ->
            try {
                val levelStr = mem.readString(args[0].toInt().toUInt(), args[1].toInt().toUInt())
                val message = mem.readString(args[2].toInt().toUInt(), args[3].toInt().toUInt())
                val level = when (levelStr.lowercase()) {
                    "verbose", "trace" -> LogLevel.VERBOSE
                    "debug" -> LogLevel.DEBUG
                    "warn", "warning" -> LogLevel.WARN
                    "error" -> LogLevel.ERROR
                    else -> LogLevel.INFO
                }
                logToKernel(kernel, level, message)
                longArrayOf(0)
            } catch (_: Exception) {
                longArrayOf(1)
            }
        }

        wasmModule.setHostFunctionHandler("host", "host_register_contract") { args ->
            try {
                val contractId = mem.readString(args[0].toInt().toUInt(), args[1].toInt().toUInt())
                val priority = args[2].toInt()
                val job = scope.launch {
                    kernel.registerContract(contractId, priority)
                }
                pendingLoadJobs.add(job)
                longArrayOf(0)
            } catch (_: Exception) {
                longArrayOf(1)
            }
        }

        wasmModule.setHostFunctionHandler("host", "host_resolve_contract") { args ->
            try {
                val contractId = mem.readString(args[0].toInt().toUInt(), args[1].toInt().toUInt())
                val requestId = args[2].toInt()
                scope.launch {
                    val providers = kernel.resolveContract(contractId)
                    val encoded = kernelJson.encodeToString(
                        ListSerializer(String.serializer()),
                        providers
                    )
                    deliverCapabilityResponse(requestId, encoded)
                }
                longArrayOf(0)
            } catch (_: Exception) {
                longArrayOf(1)
            }
        }
    }

    private fun logToKernel(kernel: TwoNoteKernel, level: LogLevel, message: String) {
        scope.launch {
            kernel.sendRequest<Unit>(
                targetNamespace = "org.twonote.system",
                action = "log",
                payload = LogRequest(level, message)
            )
        }
    }

    private fun registerUIComponent(rustSlot: String, componentId: String) {
        val kernel = kernelRef ?: return
        val slot = mapSlot(rustSlot)
        val id = "${metadata.namespace}/$componentId"

        val factory = PluginUIFactory { _: UIContext ->
            WasmPluginUI(bridge = this@WasmPluginBridge, componentId = componentId, kernel = kernel)
        }
        val title = LocalizedString {
            val locale by kernel.localeFlow.collectAsState()
            translationsByLocale[locale]?.get("plugin.name")
                ?: translationsByLocale["en"]?.get("plugin.name")
                ?: metadata.name
        }

        val job = scope.launch {
            if (isUnloaded) return@launch
            val result = kernel.sendRequest<Boolean>(
                targetNamespace = "org.twonote.ui",
                action = "open",
                payload = mapOf(
                    "slot" to slot,
                    "id" to id,
                    "title" to title,
                    "factory" to factory
                )
            )
            result.onFailure { e ->
                logToKernel(kernel, LogLevel.ERROR, "Failed to open UI component '$id': ${e.message}")
            }
            if (isUnloaded) {
                runCatching {
                    if (onCloseUi != null) {
                        onCloseUi.invoke(slot, id)
                    } else {
                        kernel.sendRequest<Boolean>(
                            targetNamespace = "org.twonote.ui",
                            action = "close",
                            payload = mapOf("slot" to slot, "id" to id),
                        )
                    }
                }
            }
        }
        pendingLoadJobs.add(job)
    }

    private suspend fun deliverCapabilityResponse(requestId: Int, result: String) {
        if (isUnloaded) return
        val bytes = result.encodeToByteArray()
        wasmMutex.withLock {
            if (isUnloaded) return@withLock
            val ptr = if (bytes.isNotEmpty()) wasmModule.allocate(bytes.size.toUInt()) else 0U
            try {
                if (bytes.isNotEmpty()) {
                    wasmModule.writeString(result, ptr, bytes.size.toUInt())
                }
                wasmModule.callExportedVoid(
                    "on_capability_response",
                    requestId,
                    ptr.toInt(),
                    bytes.size
                )
            } finally {
                if (bytes.isNotEmpty() && ptr != 0U) wasmModule.deallocate(ptr, bytes.size.toUInt())
            }
        }
    }
    fun resolveTranslation(raw: String, locale: String): String {
        if (!raw.startsWith(I18N_PREFIX)) return raw
        val body = raw.removePrefix(I18N_PREFIX)
        val parts = body.split('\u001F')
        val key = parts[0]
        val template = translationsByLocale[locale]?.get(key)
            ?: translationsByLocale["en"]?.get(key)
            ?: return key
        if (parts.size == 1) return template
        val args = parts.drop(1).toTypedArray()
        return formatTemplate(template, args)
    }

    companion object {
        private const val I18N_PREFIX = "@i18n:"
    }
}

@Composable
internal fun WasmPluginUI(
    bridge: WasmPluginBridge,
    componentId: String,
    kernel: TwoNoteKernel? = null,
) {
    bridge.uiRefreshTrigger.value
    val descriptor = bridge.getUI(componentId) ?: return
    val localeState = kernel?.localeFlow?.collectAsState()
    val locale = localeState?.value ?: "en"
    val coroutineScope = rememberCoroutineScope()

    WasmUIRenderer(
        descriptor = descriptor,
        onAction = { actionId, payload ->
            coroutineScope.launch {
                bridge.dispatchUIAction(componentId, actionId, payload)
            }
        },
        translate = { raw -> bridge.resolveTranslation(raw, locale) },
    )
}
