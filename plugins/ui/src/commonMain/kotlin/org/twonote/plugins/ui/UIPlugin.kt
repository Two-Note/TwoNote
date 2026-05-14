package org.twonote.plugins.ui

import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.CapabilityVisibility
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.UIContext
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@AutoPlugin
class UIPlugin : Plugin {
    override val metadata = PluginMeta(
        name = "Core UI Manager",
        description = "Provides the multi-pane window layout",
        namespace = "org.twonote.ui",
        version = "1.0.0",
        capabilities = listOf("org.twonote.system.claim_root")
    )

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun load(kernel: TwoNoteKernel) {
        val uiManager = UIManager()

        kernel.registerCapability<Map<String, Any>, Boolean>("open", CapabilityVisibility.PROTECTED) { payloadRaw ->
            val payload = payloadRaw as? Map<*, *>
                ?: throw IllegalArgumentException("Payload must be a Map.")

            val slot = payload["slot"] as? String ?: throw IllegalArgumentException("Missing slot.")
            val id = payload["id"] as? String ?: Uuid.random().toString()

            @Suppress("UNCHECKED_CAST")
            val factory = payload["factory"] as? PluginUIFactory
                ?: throw IllegalArgumentException("Missing or invalid 'factory'. Expected a PluginUIFactory object.")

            @Suppress("UNCHECKED_CAST")
            val pluginPayload = payload["payload"] as? Map<String, Any> ?: emptyMap()

            val component = ActiveUIComponent(id, factory, UIContext(pluginPayload))

            when (slot) {
                "leftSidebar" -> uiManager.leftSidebar = component
                "rightSidebar" -> uiManager.rightSidebar = component
                "popup" -> uiManager.popup = component
                "center" -> {
                    if (uiManager.centerTabs.none { it.id == id }) {
                        uiManager.centerTabs.add(component)
                    }
                    uiManager.activeTabId = id
                }
            }

            true
        }

        kernel.sendRequest<Unit>(
            targetNamespace = "org.twonote.system",
            action = "claim_root",
            payload = mapOf(
                "factory" to PluginUIFactory {
                    RootLayout(uiManager)
                }
            )
        )
    }
}

