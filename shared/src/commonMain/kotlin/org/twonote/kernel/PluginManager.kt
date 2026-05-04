package org.twonote.kernel

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.twonote.shared.CapabilityVisibility
import org.twonote.shared.Plugin
import org.twonote.shared.PluginMeta
import org.twonote.shared.registerCapability

class PluginManager(
    private val kernel: CoreTwoNoteKernel
) {
    private val managerMutex = Mutex()
    private val plugins = mutableMapOf<String, TrustedPluginWrapper>()
    private val pluginWrappers = mutableMapOf<String, NamespacedTwoNoteKernel>()

    suspend fun start(discoveredPlugins: List<Plugin>) {
        kernel.registerCapabilityInternal(
            name = "org.twonote.system.get_plugin_meta",
            visibility = CapabilityVisibility.PUBLIC,
            ownerNamespace = "org.twonote.system",
            inputType = String::class,
            outputType = PluginMeta::class
        ) { namespace ->
            managerMutex.withLock { plugins[namespace]?.metadata }
        }

        kernel.registerCapabilityInternal(
            name = "org.twonote.system.load_dynamic_plugin",
            visibility = CapabilityVisibility.PUBLIC,
            ownerNamespace = "org.twonote.system",
            inputType = Plugin::class,
            outputType = String::class
        ) { plugin ->
            loadDynamicPlugin(plugin as Plugin)

            "Plugin ${plugin.metadata.namespace} queued for boot."
        }

        discoveredPlugins.forEach { plugin ->
            addPlugin(plugin)
        }

        discoveredPlugins.forEach { plugin ->
            evaluateAndBoot(plugin.metadata.namespace)
        }
    }

    suspend fun loadDynamicPlugin(plugin: Plugin) {
        val safePlugin = addPlugin(plugin)
        evaluateAndBoot(safePlugin.metadata.namespace)
    }

    private suspend fun addPlugin(plugin: Plugin): Plugin {
        val rawMeta = plugin.metadata
        val trustedMeta = rawMeta.copy(
            capabilities = rawMeta.capabilities.toList(),
            publishedEvents = rawMeta.publishedEvents.toList(),
            subscribedEvents = rawMeta.subscribedEvents.toList(),
            dependencies = rawMeta.dependencies.toList()
        )

        val safePlugin = TrustedPluginWrapper(plugin, trustedMeta)

        managerMutex.withLock {
            val namespacedKernel = NamespacedTwoNoteKernel(kernel, trustedMeta)
            pluginWrappers[trustedMeta.namespace] = namespacedKernel
            plugins[trustedMeta.namespace] = safePlugin
        }

        return safePlugin
    }

    private suspend fun evaluateAndBoot(namespace: String) {
        val safePlugin = managerMutex.withLock { plugins[namespace] } ?: return
        if (safePlugin.state != PluginState.REGISTERED) return

        val dependenciesReady = safePlugin.metadata.dependencies.all { depString ->
            val depNamespace = depString.substringBefore("@")
            val depState = managerMutex.withLock { plugins[depNamespace]?.state }
            depState == PluginState.ACTIVE
        }

        if (!dependenciesReady) return

        try {
            loadPlugin(namespace)
        } catch (e: Exception) {
            println("FATAL: Plugin $namespace crashed during load: ${e.message}")
            return
        }

        cascadeBoot()
    }

    private suspend fun loadPlugin(namespace: String) {
        val (namespacedKernel, safePlugin) = managerMutex.withLock {
            Pair(pluginWrappers[namespace], plugins[namespace])
        }
        namespacedKernel ?: return
        safePlugin?.load(namespacedKernel)
    }

    private suspend fun cascadeBoot() {
        val pendingNamespaces = managerMutex.withLock {
            plugins.filterValues { it.state == PluginState.REGISTERED }.keys.toList()
        }
        pendingNamespaces.forEach { evaluateAndBoot(it) }
    }
}