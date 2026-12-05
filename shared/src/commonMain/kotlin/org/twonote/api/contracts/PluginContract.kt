package org.twonote.api.contracts

import kotlinx.serialization.Serializable

/**
 * Standard contract identifiers for replaceable TwoNote plugins.
 *
 * Plugins declare implemented contracts in [org.twonote.api.plugin.PluginMeta.contracts]
 * or register them at runtime via the kernel contract registry. Callers resolve
 * providers by contract ID rather than hardcoding implementation namespaces.
 */
object CoreContracts {
    const val EDITOR_LAYER = "org.twonote.contract.editor_layer"
    const val SIDEBAR_PANEL = "org.twonote.contract.sidebar_panel"
    const val FILE_TREE = "org.twonote.contract.file_tree"
    const val CALENDAR = "org.twonote.contract.calendar"
    const val SYNC_PROVIDER = "org.twonote.contract.sync"
    const val SETTINGS_UI = "org.twonote.contract.settings_ui"
}

/**
 * Registration entry for a plugin implementing a [CoreContracts] interface.
 *
 * @property contractId The contract identifier (e.g. [CoreContracts.EDITOR_LAYER]).
 * @property namespace The kernel-verified namespace of the implementing plugin.
 * @property priority Higher values take precedence when selecting a default provider.
 */
@Serializable
data class ContractRegistration(
    val contractId: String,
    val namespace: String,
    val priority: Int = 0,
)

/**
 * Request payload for resolving all active providers of a contract.
 */
@Serializable
data class ContractResolutionRequest(
    val contractId: String,
)

/**
 * Request payload for pinning a preferred provider namespace for a contract.
 */
@Serializable
data class SetActiveContractRequest(
    val contractId: String,
    val namespace: String,
)

/**
 * Public descriptor of a plugin implementing a contract, used by the Plugin Store / Settings UI.
 */
@Serializable
data class ContractProviderInfo(
    val contractId: String,
    val namespace: String,
    val name: String,
    val version: String,
    val isActive: Boolean,
    val isDynamic: Boolean,
)
