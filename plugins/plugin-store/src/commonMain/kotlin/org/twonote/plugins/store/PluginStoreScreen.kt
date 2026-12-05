package org.twonote.plugins.store

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.twonote.api.contracts.ContractProviderInfo
import org.twonote.api.contracts.CoreContracts
import org.twonote.plugins.loader.ApproveTrustRequest
import org.twonote.plugins.loader.InstalledWasmPluginInfo
import org.twonote.plugins.plugin_store.I18nKeys
import org.twonote.plugins.plugin_store.rememberPluginTranslations

@Composable
fun PluginStoreScreen(
    state: PluginStoreUiState,
    onSelectTab: (StoreTab) -> Unit,
    onRegistryUrlChange: (String) -> Unit,
    onRefreshRegistry: () -> Unit,
    onInstallEntry: (RegistryPluginEntry) -> Unit,
    onToggleEnabled: (namespace: String, enabled: Boolean) -> Unit = { _, _ -> },
    onUninstall: (String) -> Unit,
    onSelectContractProvider: (contractId: String, namespace: String) -> Unit,
    onApprovePending: () -> Unit,
    onReviewPending: (ApproveTrustRequest) -> Unit = {},
    onDismissPending: () -> Unit,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val translations = rememberPluginTranslations()
    DisableSelection {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        Text(
            text = translations[I18nKeys.pluginName],
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )

        if (state.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        state.errorMessage?.let { err ->
            StatusBanner(
                text = err,
                isError = true,
                dismissLabel = translations[I18nKeys.dismiss],
                onDismiss = onDismissMessage,
            )
        }

        state.statusMessage?.let { msg ->
            StatusBanner(
                text = msg,
                isError = false,
                dismissLabel = translations[I18nKeys.dismiss],
                onDismiss = onDismissMessage,
            )
        }

        PrimaryTabRow(selectedTabIndex = state.activeTab.ordinal) {
            Tab(
                selected = state.activeTab == StoreTab.DISCOVER,
                onClick = { onSelectTab(StoreTab.DISCOVER) },
                text = { Text(translations[I18nKeys.tabDiscover]) },
            )
            Tab(
                selected = state.activeTab == StoreTab.INSTALLED,
                onClick = { onSelectTab(StoreTab.INSTALLED) },
                text = { Text(translations[I18nKeys.tabInstalled]) },
            )
        }

        when (state.activeTab) {
            StoreTab.DISCOVER -> DiscoverTab(
                state = state,
                onRegistryUrlChange = onRegistryUrlChange,
                onRefreshRegistry = onRefreshRegistry,
                onInstallEntry = onInstallEntry,
            )
            StoreTab.INSTALLED -> InstalledTab(
                installed = state.installedPlugins,
                pendingApprovals = state.pendingApprovals,
                providers = state.contractProviders,
                onToggleEnabled = onToggleEnabled,
                onUninstall = onUninstall,
                onReviewPending = onReviewPending,
                onSelectContractProvider = onSelectContractProvider,
            )
        }
    }
    }

    state.pendingApproval?.let { pending ->
        TrustApprovalDialog(
            request = pending.request,
            onApprove = onApprovePending,
            onDismiss = onDismissPending,
        )
    }
}

@Composable
private fun StatusBanner(
    text: String,
    isError: Boolean,
    dismissLabel: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(dismissLabel)
            }
        }
    }
}

@Composable
private fun DiscoverTab(
    state: PluginStoreUiState,
    onRegistryUrlChange: (String) -> Unit,
    onRefreshRegistry: () -> Unit,
    onInstallEntry: (RegistryPluginEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val translations = rememberPluginTranslations()
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.registryUrl,
                onValueChange = onRegistryUrlChange,
                label = { Text(translations[I18nKeys.registryUrlLabel]) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = onRefreshRegistry,
                enabled = !state.isLoading,
            ) {
                Text(translations[I18nKeys.refresh])
            }
        }

        if (state.registryPlugins.isEmpty() && !state.isLoading) {
            Text(
                text = translations[I18nKeys.noPluginsLoaded],
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items = state.registryPlugins, key = { it.namespace }) { entry ->
                    val installed = state.installedPlugins.find { it.namespace == entry.namespace }
                    RegistryPluginCard(
                        entry = entry,
                        installedVersion = installed?.version,
                        onInstall = { onInstallEntry(entry) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RegistryPluginCard(
    entry: RegistryPluginEntry,
    installedVersion: String?,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val translations = rememberPluginTranslations()
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${entry.name} (${entry.version})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = entry.namespace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = onInstall) {
                    Text(if (installedVersion == null) translations[I18nKeys.install] else translations[I18nKeys.update])
                }
            }
            if (entry.description.isNotBlank()) {
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (entry.contracts.isNotEmpty()) {
                Text(
                    text = translations[I18nKeys.implementsContracts, entry.contracts.joinToString()],
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun InstalledTab(
    installed: List<InstalledWasmPluginInfo>,
    pendingApprovals: List<ApproveTrustRequest>,
    providers: List<ContractProviderInfo>,
    onToggleEnabled: (namespace: String, enabled: Boolean) -> Unit,
    onUninstall: (String) -> Unit,
    onReviewPending: (ApproveTrustRequest) -> Unit,
    onSelectContractProvider: (contractId: String, namespace: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val translations = rememberPluginTranslations()
    val groupedProviders = providers.groupBy { it.contractId }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pendingApprovals.isNotEmpty()) {
            item(key = "header_pending") {
                Text(
                    text = translations[I18nKeys.pendingApprovalsHeading],
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() },
                )
            }
            items(items = pendingApprovals, key = { "pending_${it.namespace}" }) { req ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = req.namespace, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = translations[I18nKeys.signerShort, req.signerPublicKeyBase64.take(16)],
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(onClick = { onReviewPending(req) }) {
                            Text(translations[I18nKeys.review])
                        }
                    }
                }
            }
        }

        item(key = "header_installed") {
            Text(
                text = translations[I18nKeys.installedWasmHeading],
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        }

        if (installed.isEmpty()) {
            item(key = "empty_installed") {
                Text(
                    text = translations[I18nKeys.noWasmInstalled],
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(items = installed, key = { "installed_${it.namespace}" }) { plugin ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val titleSuffix = buildString {
                                if (plugin.version.isNotBlank()) append(" (${plugin.version})")
                                if (!plugin.enabled) append(" • ${translations[I18nKeys.disabledBadge]}")
                            }
                            Text(
                                text = "${plugin.name}$titleSuffix",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = plugin.namespace,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            plugin.signerPublicKeyBase64?.let { key ->
                                Text(
                                    text = translations[I18nKeys.signerShort, key.take(16)],
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val toggleLabel = if (plugin.enabled) {
                                translations[I18nKeys.disable]
                            } else {
                                translations[I18nKeys.enable]
                            }
                            Switch(
                                checked = plugin.enabled,
                                onCheckedChange = { checked -> onToggleEnabled(plugin.namespace, checked) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurface,
                                    uncheckedTrackColor = MaterialTheme.colorScheme.surface,
                                    uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                                ),
                                modifier = Modifier.semantics {
                                    contentDescription = "$toggleLabel ${plugin.name}"
                                },
                            )
                            OutlinedButton(onClick = { onUninstall(plugin.namespace) }) {
                                Text(translations[I18nKeys.uninstall])
                            }
                        }
                    }
                }
            }
        }

        item(key = "divider_contracts") {
            HorizontalDivider()
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = translations[I18nKeys.activeContractProvidersHeading],
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        }

        groupedProviders.forEach { (contractId, contractList) ->
            item(key = "contract_$contractId") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = contractId,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        contractList.forEach { provider ->
                            val typeLabel = if (provider.isDynamic) {
                                translations[I18nKeys.wasmType]
                            } else {
                                translations[I18nKeys.builtInType]
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = provider.isActive,
                                        role = Role.RadioButton,
                                        onClick = { onSelectContractProvider(contractId, provider.namespace) },
                                    )
                                    .semantics(mergeDescendants = true) {}
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = provider.isActive,
                                    onClick = null,
                                )
                                Column {
                                    Text(
                                        text = "${provider.name} (${provider.version})",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = "${provider.namespace} • $typeLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrustApprovalDialog(
    request: ApproveTrustRequest,
    onApprove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val translations = rememberPluginTranslations()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(translations[I18nKeys.approveWasmPluginTitle]) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = translations[I18nKeys.namespaceLabel, request.namespace],
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = translations[I18nKeys.signerKeyLabel, request.signerPublicKeyBase64.take(24)],
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    text = translations[I18nKeys.sha256Label, request.sha256Hex.take(24)],
                    style = MaterialTheme.typography.labelSmall,
                )
                if (request.capabilities.isNotEmpty()) {
                    Text(translations[I18nKeys.requestedCapabilities], style = MaterialTheme.typography.titleSmall)
                    request.capabilities.forEach { cap ->
                        Text("• $cap", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onApprove) {
                Text(translations[I18nKeys.trustAndInstall])
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(translations[I18nKeys.cancel])
            }
        },
    )
}

@Preview
@Composable
private fun PluginStoreScreenPreview_Light() {
    MaterialTheme {
        PluginStoreScreen(
            state = PreviewStoreData.sampleState,
            onSelectTab = {},
            onRegistryUrlChange = {},
            onRefreshRegistry = {},
            onInstallEntry = {},
            onUninstall = {},
            onSelectContractProvider = { _, _ -> },
            onApprovePending = {},
            onDismissPending = {},
            onDismissMessage = {},
        )
    }
}

@Preview
@Composable
private fun PluginStoreScreenPreview_Dark() {
    MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme()) {
        PluginStoreScreen(
            state = PreviewStoreData.sampleState.copy(activeTab = StoreTab.INSTALLED),
            onSelectTab = {},
            onRegistryUrlChange = {},
            onRefreshRegistry = {},
            onInstallEntry = {},
            onUninstall = {},
            onSelectContractProvider = { _, _ -> },
            onApprovePending = {},
            onDismissPending = {},
            onDismissMessage = {},
        )
    }
}

private object PreviewStoreData {
    val sampleState = PluginStoreUiState(
        registryPlugins = listOf(
            RegistryPluginEntry(
                id = "better-md",
                name = "Better Markdown",
                description = "Fast Rust-powered Markdown editor layer.",
                namespace = "com.example.markdown",
                version = "1.2.0",
                downloadUrl = "https://plugins.twonote.de/better-md.wasm",
                contracts = listOf(CoreContracts.EDITOR_LAYER),
            )
        ),
        installedPlugins = listOf(
            InstalledWasmPluginInfo(
                namespace = "com.example.markdown",
                name = "Better Markdown",
                version = "1.2.0",
                contracts = listOf(CoreContracts.EDITOR_LAYER),
                trusted = true,
                signerPublicKeyBase64 = "MCowBQYDK2VwAyEAexampleKeyBase64",
            )
        ),
        contractProviders = listOf(
            ContractProviderInfo(
                contractId = CoreContracts.EDITOR_LAYER,
                namespace = "org.twonote.markdown",
                name = "Built-in Markdown",
                version = "1.0.0",
                isActive = true,
                isDynamic = false,
            ),
            ContractProviderInfo(
                contractId = CoreContracts.EDITOR_LAYER,
                namespace = "com.example.markdown",
                name = "Better Markdown",
                version = "1.2.0",
                isActive = false,
                isDynamic = true,
            ),
        ),
    )
}
