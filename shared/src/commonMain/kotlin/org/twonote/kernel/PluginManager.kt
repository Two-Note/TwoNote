package org.twonote.kernel

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.FileSystem
import org.twonote.api.CapabilityVisibility
import org.twonote.api.RequestContext
import org.twonote.api.DefaultFileSystem
import org.twonote.api.HostEnv
import org.twonote.api.HostEnvironment
import org.twonote.api.existsAsync
import org.twonote.api.readAsync
import org.twonote.api.writeAsync
import org.twonote.api.models.LogLevel
import org.twonote.api.models.LogRequest
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.intents.PluginIntent

import org.twonote.api.intents.parsePluginIntent

/**
 * The central orchestrator responsible for the plugin lifecycle and dependency resolution.
 *
 * The `PluginManager` manages the registration, booting, and tracking of all plugins.
 * It ensures that plugins are started in the correct order based on their
 * [PluginMeta.dependencies] and provides thread-safe access to the global plugin
 * registry using a [Mutex].
 *
 * ### Responsibilities
 * - **Dependency Tracking:** Only boots plugins when all required dependencies are [PluginState.ACTIVE].
 * - **Sandboxing:** Instantiates a [NamespacedTwoNoteKernel] for every plugin to enforce security.
 * - **Dynamic Loading:** Allows new plugins to be injected into the system at runtime.
 * - **System Capabilities:** Exposes meta-information about the ecosystem via the `"org.twonote.system"` namespace.
 * - **Intent Dispatch:** Routes platform intents (deep links, OAuth callbacks) to plugins.
 *   A plugin receives intents by registering a `handle_intent` capability
 *   (use `registerIntentHandler()` during [Plugin.load]).
 */
class PluginManager(
    private val kernel: CoreTwoNoteKernel,
    private val fs: FileSystem = DefaultFileSystem,
    private val hostEnv: HostEnvironment = HostEnv,
) {
    /**
     * Ensures atomic access to the plugin registry, preventing race conditions
     * during concurrent plugin loading (vital for KMP's multi-threaded environments).
     */
    private val managerMutex = Mutex()

    /** Tracks the supervised lifecycle state of each plugin. */
    private val plugins = mutableMapOf<String, TrustedPluginWrapper>()

    /**
     * Stores the security proxies for each plugin. Every plugin receives a unique
     * kernel instance to prevent it from spoofing other namespaces.
     */
    private val pluginWrappers = mutableMapOf<String, NamespacedTwoNoteKernel>()

    /**
     * Bootstraps the engine with an initial set of discovered plugins.
     *
     * Also registers system-level capabilities allowing plugins to query the
     * metadata of their peers or load new plugins dynamically.
     *
     * @param discoveredPlugins The list of plugins found during the initial classpath scan.
     */
    suspend fun start(discoveredPlugins: List<Plugin>) {
        kernel.logger.i("Starting PluginManager with ${discoveredPlugins.size} plugins", context = "org.twonote.kernel")

        val localePath = try { hostEnv.globalDir / "locale" } catch (_: Exception) { null }
        if (localePath != null && fs.existsAsync(localePath)) {
            val savedLocale = fs.readAsync(localePath).decodeToString().trim()
            if (savedLocale.isNotBlank()) {
                kernel.setLocale(savedLocale)
            }
        } else if (localePath != null) {
            try {
                fs.writeAsync(localePath, kernel.localeFlow.value.encodeToByteArray())
            } catch (_: Exception) {
                // Ignore in testing environments if fs is mocked or not writable
            }
        }

        kernel.registerCapabilityInternal(
            name = "org.twonote.system.log",
            visibility = CapabilityVisibility.PUBLIC,
            ownerNamespace = "org.twonote.system",
            inputType = LogRequest::class,
            outputType = Unit::class,
        ) { request ->
            val logRequest = request as LogRequest
            when (logRequest.level) {
                LogLevel.VERBOSE -> kernel.logger.v(logRequest.message, context = callerNamespace)
                LogLevel.DEBUG -> kernel.logger.d(logRequest.message, context = callerNamespace)
                LogLevel.INFO -> kernel.logger.i(logRequest.message, context = callerNamespace)
                LogLevel.WARN -> kernel.logger.w(logRequest.message, context = callerNamespace)
                LogLevel.ERROR -> kernel.logger.e(logRequest.message, context = callerNamespace)
            }
        }

        kernel.registerCapabilityInternal(
            name = "org.twonote.system.set_locale",
            visibility = CapabilityVisibility.PUBLIC,
            ownerNamespace = "org.twonote.system",
            inputType = String::class,
            outputType = Unit::class
        ) { localeTag ->
            val tag = localeTag as String
            kernel.setLocale(tag)
            if (localePath != null) fs.writeAsync(localePath, tag.encodeToByteArray())
        }

        kernel.registerCapabilityInternal(
            name = "org.twonote.system.get_locale",
            visibility = CapabilityVisibility.PUBLIC,
            ownerNamespace = "org.twonote.system",
            inputType = Unit::class,
            outputType = String::class
        ) {
            kernel.localeFlow.value
        }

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
        ) { payload ->
            val plugin = payload as? Plugin
                ?: return@registerCapabilityInternal "Invalid plugin payload."

            loadDynamicPlugin(plugin)

            "Plugin ${plugin.metadata.namespace} queued for boot."
        }

        kernel.registerCapabilityInternal(
            name = "org.twonote.system.dispatch_intent",
            visibility = CapabilityVisibility.PUBLIC,
            ownerNamespace = "org.twonote.system",
            inputType = String::class,
            outputType = Boolean::class,
        ) { payload ->
            val rawUri = payload as? String ?: return@registerCapabilityInternal false
            dispatchIntent(rawUri)
        }

        discoveredPlugins.forEach { plugin ->
            addPlugin(plugin)
        }

        discoveredPlugins.forEach { plugin ->
            evaluateAndBoot(plugin.metadata.namespace)
        }
    }

    /**
     * Integrates a new plugin into the running system.
     *
     * The plugin will be wrapped, registered, and immediately evaluated for booting.
     * If its dependencies are met, it will transition to [PluginState.ACTIVE].
     */
    suspend fun loadDynamicPlugin(plugin: Plugin) {
        val safePlugin = addPlugin(plugin)
        evaluateAndBoot(safePlugin.metadata.namespace)
    }


    /**
     * Routes a platform intent (deep link, OAuth callback) to the correct plugin.
     *
     * The raw URI is parsed via [parsePluginIntent] to extract the target namespace.
     * If the target plugin has registered a `handle_intent` capability (via
     * `registerIntentHandler()` in its [Plugin.load] method), the intent is
     * dispatched to it. Otherwise an `org.twonote.system.intent.unhandled` event
     * is published.
     *
     * Plugins that want to receive intents **must** call `registerIntentHandler()`
     * during their [Plugin.load] phase. There is no automatic opt-in via [PluginMeta].
     */
    suspend fun dispatchIntent(rawUri: String): Boolean {
        val intent = parsePluginIntent(rawUri)

        val targetPlugin = resolveTargetPlugin(intent) ?: run {
            kernel.publishEvent("org.twonote.system.intent.unhandled", intent)
            return false
        }

        kernel.getRegistration("${targetPlugin.namespace}.handle_intent") ?: run {
            kernel.publishEvent("org.twonote.system.intent.unhandled", intent)
            return false
        }

        val handled = kernel.dispatchRequest<Boolean>(
            targetNamespace = targetPlugin.namespace,
            action = "handle_intent",
            context = RequestContext("org.twonote.system"),
            payload = intent,
            expectedResultType = Boolean::class,
        )

        if (handled) {
            kernel.publishEvent("org.twonote.system.intent.handled", intent)
        } else {
            kernel.publishEvent("org.twonote.system.intent.unhandled", intent)
        }

        return handled
    }
    /**
     * Prepares a plugin for the ecosystem by creating its security sandbox.
     *
     * @param plugin The raw implementation to be ingested.
     * @return The [TrustedPluginWrapper] now managing the plugin.
     */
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

    /**
     * Evaluates a plugin's readiness based on its dependencies.
     *
     * If all dependencies listed in [PluginMeta.dependencies] are in the [PluginState.ACTIVE]
     * state, this method triggers [loadPlugin].
     *
     * @param namespace The unique ID of the plugin to evaluate.
     */
    private suspend fun evaluateAndBoot(namespace: String) {
        val safePlugin = managerMutex.withLock { plugins[namespace] } ?: return
        if (safePlugin.state != PluginState.REGISTERED) return

        val dependenciesReady = safePlugin.metadata.dependencies.all { depString ->
            val requiredNamespace = depString.substringBefore("@")
            val requirementStr = depString.substringAfter("@", "")

            val depPlugin = managerMutex.withLock { plugins[requiredNamespace] }
            if (depPlugin?.state != PluginState.ACTIVE) return@all false

            if (requirementStr.isNotEmpty()) {
                val actualVersion = SemVer.parse(depPlugin.metadata.version)
                val requirement = VersionRequirement(requirementStr)

                if (!requirement.isSatisfiedBy(actualVersion)) {
                    kernel.logger.e(
                        "Version Conflict: $requiredNamespace is ${depPlugin.metadata.version}, " +
                                "but $namespace requires $requirementStr",
                        context = "org.twonote.kernel"
                    )
                    return@all false
                }
            }
            true
        }

        if (!dependenciesReady) return

        try {
            loadPlugin(namespace)
        } catch (e: Exception) {
            kernel.logger.e("FATAL: Plugin $namespace crashed during load: ${e.message}", context = "org.twonote.kernel")
            return
        }

        cascadeBoot()
    }

    /**
     * Physically executes the plugin's entry point.
     *
     * @param namespace The unique ID of the plugin to be loaded.
     */
    private suspend fun loadPlugin(namespace: String) {
        val (namespacedKernel, safePlugin) = managerMutex.withLock {
            Pair(pluginWrappers[namespace], plugins[namespace])
        }
        namespacedKernel ?: return
        safePlugin?.load(namespacedKernel)
    }

    /**
     * A recursive boot-trigger. Whenever a plugin successfully enters [PluginState.ACTIVE],
     * this is called to check if any pending plugins were waiting on it.
     */
    private suspend fun cascadeBoot() {
        val pendingNamespaces = managerMutex.withLock {
            plugins.filterValues { it.state == PluginState.REGISTERED }.keys.toList()
        }
        pendingNamespaces.forEach { evaluateAndBoot(it) }
    }

    private suspend fun resolveTargetPlugin(intent: PluginIntent): PluginMeta? {
        val namespace = intent.targetPlugin?.lowercase() ?: return null

        return managerMutex.withLock {
            plugins[namespace]?.metadata
        }
    }
}