package org.twonote.plugins.loader

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import org.twonote.api.CapabilityVisibility
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.getFileRaw
import org.twonote.api.extensions.listFiles
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest
import org.twonote.api.extensions.writeFile
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteBytesRequest
import org.twonote.api.models.LogLevel
import org.twonote.api.models.LogRequest
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.kernel.kernelJson
import org.twonote.wasm.WasmMetadataExtractor
import org.twonote.wasm.WasmPluginBridge
import org.twonote.wasm.WasmRuntime
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class InstalledWasmPluginInfo(
    val namespace: String,
    val name: String,
    val version: String,
    val contracts: List<String>,
    val trusted: Boolean,
    val signerPublicKeyBase64: String? = null,
    val enabled: Boolean = true,
)

@Serializable
data class ApproveTrustRequest(
    val namespace: String,
    val signerPublicKeyBase64: String,
    val sha256Hex: String,
    val capabilities: List<String>,
)

@Serializable
enum class InstallStatus {
    INSTALLED,
    PENDING_APPROVAL,
    REJECTED,
}

@Serializable
data class InstallWasmRequest(
    val wasmBase64: String,
)

@Serializable
data class InstallWasmResult(
    val status: InstallStatus,
    val namespace: String? = null,
    val approvalRequest: ApproveTrustRequest? = null,
    val error: String? = null,
)

@Serializable
data class SetPluginEnabledRequest(
    val namespace: String,
    val enabled: Boolean,
)

/**
 * The Wasm Plugin Loader plugin.
 *
 * Responsible for discovering, verifying (Ed25519 + TOFU), loading, and managing
 * dynamic WebAssembly plugins in `$rootDir/plugins/`.
 */
@AutoPlugin
class PluginLoaderPlugin(
    private val allowUnsignedInDev: Boolean = false,
) : Plugin {
    override val metadata = PluginMeta(
        name = "Wasm Plugin Loader",
        description = "Dynamically loads and verifies WebAssembly plugins at runtime",
        namespace = "org.twonote.plugin-loader",
        version = "1.1.0",
        capabilities = listOf(
            "org.twonote.io.global.list",
            "org.twonote.io.global.read",
            "org.twonote.io.global.read_raw",
            "org.twonote.io.global.write",
            "org.twonote.io.global.write_raw",
            "org.twonote.io.global.delete",
            "org.twonote.system.load_dynamic_plugin",
            "org.twonote.system.unload_dynamic_plugin",
            "org.twonote.ui.close",
        ),
        publishedEvents = listOf("org.twonote.plugin-loader.*"),
        dependencies = listOf("org.twonote.io@^1.0.0")
    )

    private val stateMutex = Mutex()
    private val loadedBridges = mutableMapOf<String, WasmPluginBridge>()
    private val knownMetadata = mutableMapOf<String, PluginMeta>()
    private val installedPaths = mutableMapOf<String, String>()
    private val pendingApprovals = mutableMapOf<String, ApproveTrustRequest>()
    private val pendingPaths = mutableMapOf<String, String>()
    private val pendingBytes = mutableMapOf<String, ByteArray>()
    private lateinit var trustManager: PluginTrustManager
    private lateinit var kernelRef: TwoNoteKernel

    override suspend fun load(kernel: TwoNoteKernel) {
        kernelRef = kernel
        trustManager = PluginTrustManager(
            allowUnsignedInDev = allowUnsignedInDev,
            loadStore = {
                val raw = kernel.sendRequest<String>(
                    "org.twonote.io",
                    "global.read",
                    org.twonote.api.models.FileOperation("plugins/trust_store.json")
                ).getOrNull()
                if (raw.isNullOrBlank()) TrustStoreSnapshot()
                else runCatching {
                    kernelJson.decodeFromString(TrustStoreSnapshot.serializer(), raw)
                }.getOrDefault(TrustStoreSnapshot())
            },
            saveStore = { snapshot ->
                val encoded = kernelJson.encodeToString(TrustStoreSnapshot.serializer(), snapshot)
                kernel.writeFile("plugins/trust_store.json", encoded, global = true)
            }
        )

        registerManagementCapabilities(kernel)

        val entries = kernel.listFiles("plugins", global = true).getOrElse { emptyList() }
        for (entry in entries) {
            if (entry.endsWith(".wasm")) {
                val wasmPath = if (entry.startsWith("plugins/")) entry else "plugins/${entry.trimStart('/')}"
                runCatching { loadWasmPlugin(wasmPath, kernel) }
                    .onFailure { e ->
                        kernel.sendRequest<Unit>(
                            "org.twonote.system",
                            "log",
                            LogRequest(LogLevel.WARN, "Failed to load Wasm plugin $wasmPath: ${e.message}")
                        )
                    }
            }
        }
    }

    private suspend fun registerManagementCapabilities(kernel: TwoNoteKernel) {
        kernel.registerCapability<Unit, List<InstalledWasmPluginInfo>>(
            name = "list_installed",
            visibility = CapabilityVisibility.PUBLIC,
        ) {
            val trustedList = trustManager.listTrusted()
            val trustedByNs = trustedList.associateBy { it.namespace }
            val (bridges, metadataByNs) = stateMutex.withLock {
                loadedBridges.values.toList() to knownMetadata.toMap()
            }
            val loadedInfos = bridges.map { bridge ->
                val trust = trustedByNs[bridge.metadata.namespace]
                InstalledWasmPluginInfo(
                    namespace = bridge.metadata.namespace,
                    name = bridge.metadata.name,
                    version = bridge.metadata.version,
                    contracts = bridge.metadata.contracts,
                    trusted = trust != null,
                    signerPublicKeyBase64 = trust?.signerPublicKeyBase64,
                    enabled = trust?.enabled ?: true,
                )
            }
            val loadedNamespaces = loadedInfos.mapTo(mutableSetOf()) { it.namespace }
            val disabledOrUnloadedInfos = trustedList
                .filter { it.namespace !in loadedNamespaces }
                .map { trust ->
                    val meta = metadataByNs[trust.namespace]
                    InstalledWasmPluginInfo(
                        namespace = trust.namespace,
                        name = meta?.name ?: trust.namespace,
                        version = meta?.version ?: "",
                        contracts = meta?.contracts ?: emptyList(),
                        trusted = true,
                        signerPublicKeyBase64 = trust.signerPublicKeyBase64,
                        enabled = trust.enabled,
                    )
                }
            loadedInfos + disabledOrUnloadedInfos
        }

        kernel.registerCapability<Unit, List<ApproveTrustRequest>>(
            name = "list_pending_approvals",
            visibility = CapabilityVisibility.PUBLIC,
        ) {
            stateMutex.withLock { pendingApprovals.values.toList() }
        }

        kernel.registerCapability<ApproveTrustRequest, Boolean>(
            name = "approve_trust",
            visibility = CapabilityVisibility.PROTECTED,
        ) { req ->
            runCatching {
                WasmMetadataExtractor.validateNamespace(req.namespace)
                val (pendingReq, pendingPath, cachedBytes) = stateMutex.withLock {
                    Triple(
                        pendingApprovals[req.namespace],
                        pendingPaths[req.namespace],
                        pendingBytes[req.namespace],
                    )
                }
                if (pendingReq == null ||
                    pendingReq.signerPublicKeyBase64 != req.signerPublicKeyBase64 ||
                    pendingReq.sha256Hex != req.sha256Hex
                ) {
                    return@runCatching false
                }

                val targetPath = pendingPath ?: "plugins/${req.namespace}.wasm"
                val wasmBytes = cachedBytes ?: kernel.getFileRaw(targetPath, global = true).getOrThrow()
                val metadata = WasmMetadataExtractor.extractMetadata(wasmBytes)
                if (metadata.namespace != req.namespace) return@runCatching false

                trustManager.approve(
                    metadata = metadata,
                    signerPublicKeyBase64 = pendingReq.signerPublicKeyBase64,
                    sha256Hex = pendingReq.sha256Hex,
                )

                if (cachedBytes != null) {
                    kernel.sendRequest<Unit>(
                        "org.twonote.io",
                        "global.write_raw",
                        FileWriteBytesRequest(targetPath, wasmBytes)
                    ).getOrThrow()
                }

                stateMutex.withLock {
                    pendingApprovals.remove(req.namespace)
                    pendingPaths.remove(req.namespace)
                    pendingBytes.remove(req.namespace)
                }

                val hadExisting = stateMutex.withLock { loadedBridges.remove(metadata.namespace) != null }
                if (hadExisting) {
                    kernel.sendRequest<Boolean>("org.twonote.system", "unload_dynamic_plugin", metadata.namespace)
                }
                loadWasmPluginBytes(targetPath, wasmBytes, metadata, kernelRef)
                true
            }.getOrDefault(false)
        }

        kernel.registerCapability<String, Boolean>(
            name = "revoke_trust",
            visibility = CapabilityVisibility.PROTECTED,
        ) { namespace ->
            WasmMetadataExtractor.validateNamespace(namespace)
            val hadBridge = stateMutex.withLock { loadedBridges.remove(namespace) != null }
            if (hadBridge) {
                kernel.sendRequest<Boolean>("org.twonote.system", "unload_dynamic_plugin", namespace)
            }
            trustManager.revoke(namespace)
        }

        kernel.registerCapability<String, Boolean>(
            name = "uninstall",
            visibility = CapabilityVisibility.PROTECTED,
        ) { namespace ->
            WasmMetadataExtractor.validateNamespace(namespace)
            val (hadBridge, knownPath) = stateMutex.withLock {
                val bridge = loadedBridges.remove(namespace)
                val path = installedPaths.remove(namespace)
                knownMetadata.remove(namespace)
                pendingApprovals.remove(namespace)
                pendingPaths.remove(namespace)
                pendingBytes.remove(namespace)
                (bridge != null) to path
            }
            val unloaded = if (hadBridge) {
                kernel.sendRequest<Boolean>("org.twonote.system", "unload_dynamic_plugin", namespace).getOrDefault(false)
            } else {
                false
            }
            val deletePath = knownPath ?: "plugins/$namespace.wasm"
            val deleted = kernel.sendRequest<Unit>("org.twonote.io", "global.delete", FileOperation(deletePath)).isSuccess
            val revoked = trustManager.revoke(namespace)
            unloaded || deleted || revoked
        }

        kernel.registerCapability<SetPluginEnabledRequest, Boolean>(
            name = "set_enabled",
            visibility = CapabilityVisibility.PROTECTED,
        ) { req ->
            WasmMetadataExtractor.validateNamespace(req.namespace)
            val ok = trustManager.setEnabled(req.namespace, req.enabled)
            if (!ok) return@registerCapability false
            if (!req.enabled) {
                val hadBridge = stateMutex.withLock { loadedBridges.remove(req.namespace) != null }
                if (hadBridge) {
                    kernel.sendRequest<Boolean>("org.twonote.system", "unload_dynamic_plugin", req.namespace)
                }
                true
            } else {
                val (alreadyLoaded, knownPath) = stateMutex.withLock {
                    loadedBridges.containsKey(req.namespace) to installedPaths[req.namespace]
                }
                if (alreadyLoaded) {
                    true
                } else {
                    val path = knownPath ?: "plugins/${req.namespace}.wasm"
                    val loaded = runCatching { loadWasmPlugin(path, kernel) }.isSuccess
                    if (!loaded) {
                        trustManager.setEnabled(req.namespace, false)
                    }
                    loaded
                }
            }
        }

        @OptIn(ExperimentalEncodingApi::class)
        kernel.registerCapability<InstallWasmRequest, InstallWasmResult>(
            name = "install_wasm",
            visibility = CapabilityVisibility.PROTECTED,
        ) { req ->
            runCatching {
                val wasmBytes = Base64.decode(req.wasmBase64)
                val metadata = WasmMetadataExtractor.extractMetadata(wasmBytes)

                when (val verification = trustManager.verifyForLoad(metadata, wasmBytes)) {
                    is TrustVerificationResult.ApprovalRequired -> {
                        val approvalReq = ApproveTrustRequest(
                            namespace = metadata.namespace,
                            signerPublicKeyBase64 = verification.signature.publicKeyBase64,
                            sha256Hex = verification.sha256Hex,
                            capabilities = metadata.capabilities,
                        )
                        stateMutex.withLock {
                            pendingApprovals[metadata.namespace] = approvalReq
                            pendingBytes[metadata.namespace] = wasmBytes
                        }
                        return@runCatching InstallWasmResult(
                            status = InstallStatus.PENDING_APPROVAL,
                            namespace = metadata.namespace,
                            approvalRequest = approvalReq,
                        )
                    }
                    is TrustVerificationResult.Trusted -> Unit
                }

                val targetPath = "plugins/${metadata.namespace}.wasm"
                kernel.sendRequest<Unit>(
                    "org.twonote.io",
                    "global.write_raw",
                    FileWriteBytesRequest(targetPath, wasmBytes)
                ).getOrThrow()

                val hadExisting = stateMutex.withLock { loadedBridges.remove(metadata.namespace) != null }
                if (hadExisting) {
                    kernel.sendRequest<Boolean>("org.twonote.system", "unload_dynamic_plugin", metadata.namespace)
                }
                loadWasmPluginBytes(targetPath, wasmBytes, metadata, kernel)
                InstallWasmResult(status = InstallStatus.INSTALLED, namespace = metadata.namespace)
            }.getOrElse { error ->
                InstallWasmResult(status = InstallStatus.REJECTED, error = error.message)
            }
        }
    }

    private suspend fun loadWasmPlugin(wasmPath: String, kernel: TwoNoteKernel) {
        val wasmBytes = kernel.getFileRaw(wasmPath, global = true).getOrThrow()
        val metadata = WasmMetadataExtractor.extractMetadata(wasmBytes)
        stateMutex.withLock {
            knownMetadata[metadata.namespace] = metadata
            installedPaths[metadata.namespace] = wasmPath
        }

        when (val verification = trustManager.verifyForLoad(metadata, wasmBytes)) {
            is TrustVerificationResult.ApprovalRequired -> {
                val approvalReq = ApproveTrustRequest(
                    namespace = metadata.namespace,
                    signerPublicKeyBase64 = verification.signature.publicKeyBase64,
                    sha256Hex = verification.sha256Hex,
                    capabilities = metadata.capabilities,
                )
                stateMutex.withLock {
                    pendingApprovals[metadata.namespace] = approvalReq
                    pendingPaths[metadata.namespace] = wasmPath
                }
                kernel.sendRequest<Unit>(
                    "org.twonote.system",
                    "log",
                    LogRequest(LogLevel.INFO, "Wasm plugin ${metadata.namespace} ($wasmPath) requires user trust approval")
                )
                kernel.publishEvent(
                    "org.twonote.plugin-loader.approval_required",
                    kernelJson.encodeToString(ApproveTrustRequest.serializer(), approvalReq)
                )
                return
            }
            is TrustVerificationResult.Trusted -> Unit
        }

        loadWasmPluginBytes(wasmPath, wasmBytes, metadata, kernel)
    }

    private suspend fun loadWasmPluginBytes(
        wasmPath: String,
        wasmBytes: ByteArray,
        metadata: PluginMeta,
        kernel: TwoNoteKernel,
    ) {
        val wasmInstance = WasmRuntime.getInstance().load(wasmBytes)
        val translations = WasmMetadataExtractor.extractTranslations(wasmBytes)
        val bridge = WasmPluginBridge(
            wasmModule = wasmInstance,
            metadata = metadata,
            translationsByLocale = translations,
            onCloseUi = { slot, fullId ->
                kernel.sendRequest<Boolean>(
                    targetNamespace = "org.twonote.ui",
                    action = "close",
                    payload = mapOf("slot" to slot, "id" to fullId),
                )
            },
        )
        stateMutex.withLock {
            loadedBridges[metadata.namespace] = bridge
            knownMetadata[metadata.namespace] = metadata
            installedPaths[metadata.namespace] = wasmPath
        }

        kernel.sendRequest<String>(
            "org.twonote.system",
            "load_dynamic_plugin",
            bridge
        ).onFailure { error ->
            stateMutex.withLock {
                loadedBridges.remove(metadata.namespace)
                installedPaths.remove(metadata.namespace)
            }
            bridge.unload()
            throw error
        }
    }
}
