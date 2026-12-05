package org.twonote.plugins.store

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.SHA256
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.twonote.api.CoreUISlots
import org.twonote.api.LocalAppKernel
import org.twonote.api.PluginUIFactory
import org.twonote.api.SecurityException
import org.twonote.api.Subscription
import org.twonote.api.TwoNoteKernel
import org.twonote.api.contracts.ContractProviderInfo
import org.twonote.api.contracts.SetActiveContractRequest
import org.twonote.api.extensions.getSetting
import org.twonote.api.extensions.registerSettingSchema
import org.twonote.api.extensions.sendRequest
import org.twonote.api.extensions.setSetting
import org.twonote.api.models.SchemaEntry
import org.twonote.api.models.SettingScope
import org.twonote.api.models.SettingType
import org.twonote.api.models.SettingsSchema
import org.twonote.api.models.UIHint
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.components.ToolbarButton
import org.twonote.kernel.kernelJson
import org.twonote.plugins.loader.ApproveTrustRequest
import org.twonote.plugins.loader.InstallStatus
import org.twonote.plugins.loader.InstallWasmRequest
import org.twonote.plugins.loader.InstallWasmResult
import org.twonote.plugins.loader.InstalledWasmPluginInfo
import org.twonote.plugins.loader.SetPluginEnabledRequest
import org.twonote.plugins.plugin_store.I18nKeys
import org.twonote.plugins.plugin_store.loadPluginTranslations
import org.twonote.plugins.plugin_store.localized
import org.twonote.plugins.plugin_store.rememberPluginTranslations
import org.twonote.wasm.WasmMetadataExtractor
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@AutoPlugin
class PluginStorePlugin : Plugin {

    override val metadata = PluginMeta(
        name = "Plugin Store",
        description = "Browse, verify, approve, and manage Wasm plugins and contract providers",
        namespace = "org.twonote.plugin-store",
        version = "1.0.0",
        dependencies = listOf(
            "org.twonote.ui@^1.0.0",
            "org.twonote.settings@^1.0.0",
            "org.twonote.plugin-loader@^1.1.0",
        ),
        capabilities = listOf(
            "org.twonote.ui.open",
            "org.twonote.ui.close",
            "org.twonote.settings.*",
            "org.twonote.plugin-loader.*",
            "org.twonote.system.set_active_contract",
        ),
        subscribedEvents = listOf(
            "org.twonote.plugin-loader.approval_required",
        ),
    )

    private var scope: CoroutineScope? = null
    private val uiState = MutableStateFlow(PluginStoreUiState())
    private var approvalSub: Subscription? = null
    private lateinit var kernelRef: TwoNoteKernel

    private var httpClient: HttpClient? = null

    override suspend fun load(kernel: TwoNoteKernel) {
        kernelRef = kernel
        val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = pluginScope
        httpClient = HttpClient()

        kernel.registerSettingSchema(
            SettingsSchema(
                pluginNamespace = metadata.namespace,
                localizedPluginName = localized(I18nKeys.pluginName),
                entries = listOf(
                    SchemaEntry(
                        key = KEY_REGISTRY_URL,
                        displayName = "Plugin Registry URL",
                        type = SettingType.STRING,
                        description = "JSON index URL for discovering Wasm plugins",
                        uiHint = UIHint.TEXT_FIELD,
                        defaultValue = PluginStoreUiState.DEFAULT_REGISTRY_URL,
                        localizedDisplayName = localized(I18nKeys.registryUrlLabel),
                        localizedDescription = localized(I18nKeys.registryUrlDescription),
                    )
                )
            )
        )

        val savedUrl = kernel.getSetting(KEY_REGISTRY_URL, SettingScope.GLOBAL).getOrNull() as? String
        if (!savedUrl.isNullOrBlank()) {
            uiState.update { it.copy(registryUrl = savedUrl) }
        }

        restoreActiveContractProviders(kernel)

        approvalSub = kernel.subscribe<String>("org.twonote.plugin-loader.approval_required") { rawJson ->
            runCatching {
                val req = kernelJson.decodeFromString(ApproveTrustRequest.serializer(), rawJson)
                uiState.update { it.copy(pendingApproval = PendingApproval(request = req)) }
                scope?.launch { openStoreTab(kernel) }
            }
        }

        val initialPending = kernel.sendRequest<List<ApproveTrustRequest>>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "list_pending_approvals",
            payload = Unit,
        ).getOrDefault(emptyList())
        if (initialPending.isNotEmpty()) {
            uiState.update { state ->
                state.copy(
                    pendingApprovals = initialPending,
                    pendingApproval = state.pendingApproval ?: PendingApproval(request = initialPending.first()),
                )
            }
            pluginScope.launch { openStoreTab(kernel) }
        }

        injectToolbarButton(kernel)
    }

    override fun unload() {
        approvalSub?.cancel()
        approvalSub = null
        httpClient?.close()
        httpClient = null
        scope?.cancel()
        scope = null
    }

    private suspend fun injectToolbarButton(kernel: TwoNoteKernel) {
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.TOOLBAR_BOTTOM,
                "id" to "twonote-plugin-store-button",
                "factory" to PluginUIFactory { _ ->
                    CompositionLocalProvider(LocalAppKernel provides kernel) {
                        val uiScope = rememberCoroutineScope()
                        val translations = rememberPluginTranslations()
                        ToolbarButton(
                            iconName = "plus",
                            tooltip = translations[I18nKeys.openPluginStore],
                            modifier = Modifier.semantics {
                                contentDescription = translations[I18nKeys.openPluginStore]
                            },
                            onClick = { uiScope.launch { openStoreTab(kernel) } },
                        )
                    }
                }
            )
        )
    }

    private suspend fun openStoreTab(kernel: TwoNoteKernel) {
        refreshInstalledAndContracts()
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.CENTER,
                "id" to "twonote-plugin-store-tab",
                "title" to localized(I18nKeys.pluginName),
                "factory" to PluginUIFactory { _ ->
                    CompositionLocalProvider(LocalAppKernel provides kernel) {
                        val state by uiState.collectAsState()
                        PluginStoreScreen(
                            state = state,
                            onSelectTab = { tab -> uiState.update { it.copy(activeTab = tab) } },
                            onRegistryUrlChange = { url -> uiState.update { it.copy(registryUrl = url) } },
                            onRefreshRegistry = { scope?.launch { refreshRegistry() } },
                            onInstallEntry = { entry -> scope?.launch { installFromRegistry(entry) } },
                            onToggleEnabled = { ns, enabled -> scope?.launch { setPluginEnabled(ns, enabled) } },
                            onUninstall = { ns -> scope?.launch { uninstallPlugin(ns) } },
                            onSelectContractProvider = { contractId, ns ->
                                scope?.launch { selectContractProvider(contractId, ns) }
                            },
                            onApprovePending = { scope?.launch { approvePendingInstall() } },
                            onReviewPending = { req ->
                                uiState.update { it.copy(pendingApproval = PendingApproval(request = req)) }
                            },
                            onDismissPending = { uiState.update { it.copy(pendingApproval = null) } },
                            onDismissMessage = {
                                uiState.update { it.copy(errorMessage = null, statusMessage = null) }
                            },
                        )
                    }
                }
            )
        )
    }

    private suspend fun refreshRegistry() {
        val rawUrl = uiState.value.registryUrl
        val client = httpClient ?: return
        val translations = loadPluginTranslations(kernelRef.localeFlow.value)
        uiState.update { it.copy(isLoading = true, errorMessage = null) }
        kernelRef.setSetting(KEY_REGISTRY_URL, rawUrl.trim(), SettingScope.GLOBAL)
        runCatching {
            validateRegistryUrl(rawUrl)
            val url = normalizeRegistryUrl(rawUrl)
            val raw = client.get(url).bodyAsText()
            val index = kernelJson.decodeFromString(PluginRegistryIndex.serializer(), raw)
            uiState.update {
                it.copy(
                    isLoading = false,
                    registryPlugins = index.plugins,
                    statusMessage = translations[I18nKeys.loadedPluginsStatus, index.plugins.size],
                )
            }
        }.onFailure { e ->
            uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = translations[I18nKeys.fetchRegistryFailed, e.message ?: ""],
                )
            }
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun installFromRegistry(entry: RegistryPluginEntry) {
        val client = httpClient ?: return
        val translations = loadPluginTranslations(kernelRef.localeFlow.value)
        uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
        runCatching {
            validateRegistryUrl(entry.downloadUrl)
            val bytes = client.get(entry.downloadUrl).readRawBytes()
            if (bytes.size > MAX_WASM_DOWNLOAD_BYTES) {
                throw IllegalArgumentException(
                    translations[I18nKeys.wasmExceedsMaxSize, MAX_WASM_DOWNLOAD_BYTES / (1024 * 1024)]
                )
            }
            verifyDownloadedPlugin(bytes, entry)

            val encoded = Base64.encode(bytes)
            val result = kernelRef.sendRequest<InstallWasmResult>(
                targetNamespace = "org.twonote.plugin-loader",
                action = "install_wasm",
                payload = InstallWasmRequest(wasmBase64 = encoded),
            ).getOrThrow()

            when (result.status) {
                InstallStatus.INSTALLED -> {
                    refreshInstalledAndContracts()
                    uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = translations[I18nKeys.installedStatus, entry.name, entry.version],
                        )
                    }
                }
                InstallStatus.PENDING_APPROVAL -> {
                    val approval = result.approvalRequest
                    uiState.update {
                        it.copy(
                            isLoading = false,
                            pendingApproval = approval?.let { req ->
                                PendingApproval(request = req)
                            },
                        )
                    }
                }
                InstallStatus.REJECTED -> {
                    uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.error ?: translations[I18nKeys.pluginRejected],
                        )
                    }
                }
            }
        }.onFailure { e ->
            uiState.update {
                it.copy(isLoading = false, errorMessage = translations[I18nKeys.installFailed, e.message ?: ""])
            }
        }
    }

    private suspend fun approvePendingInstall() {
        val pending = uiState.value.pendingApproval ?: return
        val translations = loadPluginTranslations(kernelRef.localeFlow.value)
        uiState.update { it.copy(isLoading = true, errorMessage = null) }

        val result = kernelRef.sendRequest<Boolean>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "approve_trust",
            payload = pending.request,
        )
        refreshInstalledAndContracts()
        val approved = result.getOrDefault(false)
        uiState.update {
            it.copy(
                isLoading = false,
                pendingApproval = if (approved) null else it.pendingApproval,
                statusMessage = if (approved) translations[I18nKeys.approvedAndLoadedStatus, pending.request.namespace] else null,
                errorMessage = if (!approved) translations[I18nKeys.approvalFailed, pending.request.namespace] else null,
            )
        }
    }

    private suspend fun setPluginEnabled(namespace: String, enabled: Boolean) {
        val translations = loadPluginTranslations(kernelRef.localeFlow.value)
        uiState.update { it.copy(isLoading = true, errorMessage = null) }
        val ok = kernelRef.sendRequest<Boolean>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "set_enabled",
            payload = SetPluginEnabledRequest(namespace = namespace, enabled = enabled),
        ).getOrDefault(false)
        refreshInstalledAndContracts()
        uiState.update {
            it.copy(
                isLoading = false,
                statusMessage = if (ok) {
                    if (enabled) translations[I18nKeys.enabledStatus, namespace]
                    else translations[I18nKeys.disabledStatus, namespace]
                } else null,
                errorMessage = if (!ok) translations[I18nKeys.toggleEnabledFailed, namespace] else null,
            )
        }
    }

    private suspend fun uninstallPlugin(namespace: String) {
        val translations = loadPluginTranslations(kernelRef.localeFlow.value)
        uiState.update { it.copy(isLoading = true, errorMessage = null) }
        val ok = kernelRef.sendRequest<Boolean>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "uninstall",
            payload = namespace,
        ).getOrDefault(false)
        refreshInstalledAndContracts()
        uiState.update {
            it.copy(
                isLoading = false,
                statusMessage = if (ok) translations[I18nKeys.uninstalledStatus, namespace] else null,
                errorMessage = if (!ok) translations[I18nKeys.uninstallFailed, namespace] else null,
            )
        }
    }

    private suspend fun selectContractProvider(contractId: String, namespace: String) {
        val translations = loadPluginTranslations(kernelRef.localeFlow.value)
        val ok = kernelRef.sendRequest<Boolean>(
            targetNamespace = "org.twonote.system",
            action = "set_active_contract",
            payload = SetActiveContractRequest(contractId, namespace),
        ).getOrDefault(false)

        if (ok) {
            val existing = loadPinnedContracts()
            val updated = existing + (contractId to namespace)
            kernelRef.setSetting(
                KEY_PINNED_CONTRACTS,
                kernelJson.encodeToString(
                    MapSerializer(String.serializer(), String.serializer()),
                    updated
                ),
                SettingScope.GLOBAL,
            )
            refreshInstalledAndContracts()
            uiState.update { it.copy(statusMessage = translations[I18nKeys.activeProviderStatus, contractId, namespace]) }
        }
    }

    private suspend fun restoreActiveContractProviders(kernel: TwoNoteKernel) {
        val pinned = loadPinnedContracts(kernel)
        pinned.forEach { (contractId, namespace) ->
            kernel.sendRequest<Boolean>(
                targetNamespace = "org.twonote.system",
                action = "set_active_contract",
                payload = SetActiveContractRequest(contractId, namespace),
            )
        }
    }

    private suspend fun loadPinnedContracts(kernel: TwoNoteKernel = kernelRef): Map<String, String> {
        val raw = kernel.getSetting(KEY_PINNED_CONTRACTS, SettingScope.GLOBAL).getOrNull() as? String
            ?: return emptyMap()
        return runCatching {
            kernelJson.decodeFromString(
                MapSerializer(String.serializer(), String.serializer()),
                raw
            )
        }.getOrDefault(emptyMap())
    }

    private suspend fun refreshInstalledAndContracts() {
        val installed = kernelRef.sendRequest<List<InstalledWasmPluginInfo>>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "list_installed",
            payload = Unit,
        ).getOrDefault(emptyList())

        val pending = kernelRef.sendRequest<List<ApproveTrustRequest>>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "list_pending_approvals",
            payload = Unit,
        ).getOrDefault(emptyList())

        val providers = kernelRef.sendRequest<List<ContractProviderInfo>>(
            targetNamespace = "org.twonote.system",
            action = "list_contract_providers",
            payload = "",
        ).getOrDefault(emptyList())

        uiState.update {
            it.copy(
                installedPlugins = installed,
                pendingApprovals = pending,
                contractProviders = providers,
            )
        }
    }

    companion object {
        private const val KEY_REGISTRY_URL = "registry_url"
        private const val KEY_PINNED_CONTRACTS = "pinned_contracts_json"
        private const val MAX_WASM_DOWNLOAD_BYTES = 32 * 1024 * 1024

        internal fun normalizeRegistryUrl(url: String): String {
            val trimmed = url.trim()
            val pathPart = trimmed.substringBefore('?').substringBefore('#')
            if (pathPart.endsWith(".json", ignoreCase = true)) {
                return trimmed
            }
            val queryOrFragmentIndex = trimmed.indexOfAny(charArrayOf('?', '#'))
            return if (queryOrFragmentIndex >= 0) {
                val base = trimmed.substring(0, queryOrFragmentIndex).trimEnd('/')
                val suffix = trimmed.substring(queryOrFragmentIndex)
                "$base/registry.json$suffix"
            } else {
                "${trimmed.trimEnd('/')}/registry.json"
            }
        }

        internal fun validateRegistryUrl(url: String) {
            val trimmed = url.trim()
            val isHttps = trimmed.startsWith("https://", ignoreCase = true)
            val isLocalHttp = trimmed.startsWith("http://localhost", ignoreCase = true) ||
                trimmed.startsWith("http://127.0.0.1", ignoreCase = true)
            if (!isHttps && !isLocalHttp) {
                throw IllegalArgumentException("Only HTTPS URLs (or localhost for development) are permitted: $url")
            }
        }

        internal suspend fun verifyDownloadedPlugin(bytes: ByteArray, entry: RegistryPluginEntry) {
            val metadata = WasmMetadataExtractor.extractMetadata(bytes)
            if (metadata.namespace != entry.namespace) {
                throw SecurityException(
                    "Downloaded plugin namespace '${metadata.namespace}' does not match registry entry '${entry.namespace}'"
                )
            }
            if (entry.signerPublicKeyBase64.isNotBlank()) {
                val sig = WasmMetadataExtractor.extractSignature(bytes)
                    ?: throw SecurityException("Downloaded plugin is unsigned, expected signer ${entry.signerPublicKeyBase64}")
                if (sig.publicKeyBase64 != entry.signerPublicKeyBase64) {
                    throw SecurityException("Downloaded plugin signer key does not match registry entry")
                }
            }
            if (entry.sha256Hex.isNotBlank()) {
                val signable = WasmMetadataExtractor.computeSignablePayload(bytes)
                val digest = CryptographyProvider.Default.get(SHA256).hasher().hash(signable)
                val actualHex = digest.joinToString("") { byte ->
                    val v = byte.toInt() and 0xFF
                    val hex = v.toString(16)
                    if (hex.length == 1) "0$hex" else hex
                }
                if (!actualHex.equals(entry.sha256Hex, ignoreCase = true)) {
                    throw SecurityException("Downloaded plugin SHA-256 mismatch: expected ${entry.sha256Hex}, got $actualHex")
                }
            }
        }
    }
}
