package org.twonote.plugins.settings

import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.CapabilityVisibility
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.SecurityException
import org.twonote.api.TopicMatcher
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest

@AutoPlugin
class SettingsPlugin: Plugin {
    override val metadata = PluginMeta(
        name = "Settings",
        description = "Handles persistence and state of application settings",
        namespace = "org.twonote.settings",
        version = "1.0.0",
        capabilities = listOf()
    )

    //TODO: Store persistently
    private val store = mutableMapOf<String, Any>()

    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.registerCapability<String, Any?>("get", CapabilityVisibility.PUBLIC) { payload ->
            val namespacedKey = "${this.callerNamespace}.$payload"

            store[namespacedKey]
        }

        kernel.registerCapability<Map<String, Any>, Boolean>("set", CapabilityVisibility.PUBLIC) { payload ->
            val map = payload as? Map<*, *> ?: throw IllegalArgumentException("Payload must be Map")
            val rawKey = map["key"] as? String ?: throw IllegalArgumentException("Missing key")
            val value = map["value"] ?: throw IllegalArgumentException("Missing value")

            val isAbsolute = rawKey.contains(".")
            val targetKey = if (isAbsolute) rawKey else "${this.callerNamespace}.$rawKey"

            if (isAbsolute && !targetKey.startsWith(this.callerNamespace)) {
                val callerMeta = kernel.sendRequest<PluginMeta>("org.twonote.system", "get_plugin_meta", callerNamespace)
                val writeCapability = "org.twonote.settings.write.$targetKey"
                val hasSpecificWrite = TopicMatcher.isAllowed(writeCapability, callerMeta.getOrThrow().capabilities)

                if (!hasSpecificWrite) {
                    throw SecurityException("Unauthorized cross-namespace setting write for '$targetKey'.")
                }
            }

            //TODO: possibly a race condition here!
            store[targetKey] = value

            kernel.publishEvent("org.twonote.settings.changed.$targetKey", value)

            // TODO: Save to disk

            true
        }
    }
}