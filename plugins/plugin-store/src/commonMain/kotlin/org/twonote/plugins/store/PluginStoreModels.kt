package org.twonote.plugins.store

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import org.twonote.api.contracts.ContractProviderInfo
import org.twonote.plugins.loader.ApproveTrustRequest
import org.twonote.plugins.loader.InstalledWasmPluginInfo

@Serializable
data class RegistryPluginEntry(
    val id: String,
    val name: String,
    val description: String = "",
    val namespace: String,
    val version: String,
    val downloadUrl: String,
    val sha256Hex: String = "",
    val signerPublicKeyBase64: String = "",
    val contracts: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
)

@Serializable
data class PluginRegistryIndex(
    val plugins: List<RegistryPluginEntry> = emptyList(),
)

enum class StoreTab {
    DISCOVER,
    INSTALLED,
}

@Immutable
data class PendingApproval(
    val request: ApproveTrustRequest,
    val wasmBase64: String? = null,
)

@Immutable
data class PluginStoreUiState(
    val activeTab: StoreTab = StoreTab.DISCOVER,
    val registryUrl: String = DEFAULT_REGISTRY_URL,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val registryPlugins: List<RegistryPluginEntry> = emptyList(),
    val installedPlugins: List<InstalledWasmPluginInfo> = emptyList(),
    val pendingApprovals: List<ApproveTrustRequest> = emptyList(),
    val contractProviders: List<ContractProviderInfo> = emptyList(),
    val pendingApproval: PendingApproval? = null,
) {
    companion object {
        const val DEFAULT_REGISTRY_URL = "https://plugins.twonote.de/registry.json"
    }
}
