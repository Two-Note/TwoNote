package org.twonote.plugins.ui

import androidx.compose.material3.MaterialTheme
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.CapabilityVisibility
import org.twonote.api.CoreUISlots
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.UIContext
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest
import org.twonote.icons.AppSvgIcon
import androidx.compose.material3.Text
import org.twonote.icons.IconSize
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Core UI management plugin providing TwoNote's adaptive multi-pane layout system.
 *
 * Registers the `open` capability allowing other plugins to inject UI components into slots
 * defined by [CoreUISlots]. Automatically adapts between [CompactLayout], [LandscapeCompactLayout],
 * and [ExpandedLayout] based on window dimensions.
 *
 * Claims the root UI slot from the system plugin during [load].
 */
@AutoPlugin
class UIPlugin : Plugin {
    override val metadata = PluginMeta(
        name = "Core UI Manager",
        description = "Provides the multi-pane window layout",
        namespace = "org.twonote.ui",
        version = "1.0.0",
        capabilities = listOf("org.twonote.system.claim_root")
    )

    /**
     * Initializes the UI manager, registers the `open` capability, and claims the root layout.
     *
     * The `open` capability accepts a payload map with:
     * - `slot`: [String] matching a [CoreUISlots] constant
     * - `id`: [String] unique component identifier (auto-generated if omitted)
     * - `factory`: [PluginUIFactory] that renders the component
     * - `payload`: [Map]<[String], [Any]> optional context (e.g., `fileName`, `title`, `shortContent`)
     *
     * @param kernel The application kernel instance providing capability registration.
     */
    @OptIn(ExperimentalUuidApi::class)
    override suspend fun load(kernel: TwoNoteKernel) {
        val uiManager = UIManager()

        // Example toolbar components — replace with real plugin contributions
        uiManager.toolbarTop.add(ActiveUIComponent("toolbar-top-example", PluginUIFactory {
            val onSurface = MaterialTheme.colorScheme.onSurfaceVariant
            AppSvgIcon(name = "pen", size = IconSize.LARGE_DESKTOP, tint = onSurface)
        }, UIContext()))

        uiManager.toolbarBottom.add(ActiveUIComponent("toolbar-bottom-example", PluginUIFactory {
            Text("T")
        }, UIContext()))
        uiManager.toolbarBottom.add(ActiveUIComponent("toolbar-bottom-example-2", PluginUIFactory {
            Text("T")
        }, UIContext()))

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

            // Get the caller's plugin name for use as tab title fallback
            val callerPluginName = try {
                kernel.sendRequest<PluginMeta>(
                    targetNamespace = "org.twonote.system",
                    action = "get_plugin_meta",
                    payload = this@registerCapability.callerNamespace
                ).getOrNull()?.name
            } catch (e: Exception) {
                null
            }

            // Enrich the payload with plugin name if no fileName is provided
            val enrichedPayload = if (pluginPayload["fileName"] == null && callerPluginName != null) {
                pluginPayload + ("pluginName" to callerPluginName)
            } else {
                pluginPayload
            }

            val component = ActiveUIComponent(id, factory, UIContext(enrichedPayload))

            when (slot) {
                CoreUISlots.LEFT_SIDEBAR -> uiManager.leftSidebar = component
                CoreUISlots.RIGHT_SIDEBAR -> uiManager.rightSidebar = component
                CoreUISlots.POPUP -> uiManager.popup = component
                CoreUISlots.TOOLBAR_TOP -> uiManager.toolbarTop.add(component)
                CoreUISlots.TOOLBAR_BOTTOM -> uiManager.toolbarBottom.add(component)
                CoreUISlots.COMPACT_TOP_BAR_LEFT -> uiManager.compactTopBarLeft.add(component)
                CoreUISlots.COMPACT_TOP_BAR_RIGHT -> uiManager.compactTopBarRight.add(component)
                CoreUISlots.CENTER, -> {
                    if (uiManager.centerTabs.none { it.id == id }) {
                        uiManager.centerTabs.add(component)
                    }
                    uiManager.activeTabId = id
                    uiManager.activeFileName = (enrichedPayload["fileName"] as? String)
                        ?: (enrichedPayload["pluginName"] as? String)
                        ?: id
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

