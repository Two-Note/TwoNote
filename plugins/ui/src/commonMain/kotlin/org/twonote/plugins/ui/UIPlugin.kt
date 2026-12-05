package org.twonote.plugins.ui

import androidx.compose.runtime.CompositionLocalProvider
import org.twonote.api.*
import org.twonote.api.extensions.onSettingChanged
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.registerSettingSchema
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.SchemaEntry
import org.twonote.api.models.SettingType
import org.twonote.api.models.SettingsSchema
import org.twonote.api.models.UIHint
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.plugins.ui.theme.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.twonote.api.i18n.I18nConfig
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
        capabilities = listOf(
            "org.twonote.system.claim_root",
            "org.twonote.system.set_locale",
            "org.twonote.settings.get",
        ),
        dependencies = listOf("org.twonote.settings@^1.0.0"),
        publishedEvents = listOf("org.twonote.ui.ready"),
        subscribedEvents = listOf("org.twonote.ui.setting.changed"),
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
        val uiManager = UIManager(kernel)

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
                CoreUISlots.TOOLBAR_TOP -> {
                    if (uiManager.toolbarTop.none { it.id == id }) {
                        uiManager.toolbarTop.add(component)
                    }
                }
                CoreUISlots.TOOLBAR_BOTTOM -> uiManager.toolbarBottom.add(component)
                CoreUISlots.COMPACT_TOP_BAR_LEFT -> uiManager.compactTopBarLeft.add(component)
                CoreUISlots.COMPACT_TOP_BAR_RIGHT -> uiManager.compactTopBarRight.add(component)
                CoreUISlots.CENTER -> {
                    if (uiManager.centerTabs.none { it.id == id }) {
                        uiManager.centerTabs.add(component)
                    }
                    uiManager.activeTabId = id
                    uiManager.activeFileName = (enrichedPayload["fileName"] as? String)
                        ?: (enrichedPayload["pluginName"] as? String)
                                ?: id
                    if (uiManager.windowSize == WindowSize.COMPACT) {
                        uiManager.leftSidebarCollapsed = true
                        uiManager.rightSidebarCollapsed = true
                    }
                }
            }

            true
        }

        kernel.registerCapability<Map<String, Any>, Boolean>("close", CapabilityVisibility.PROTECTED) { payloadRaw ->
            val payload = payloadRaw as? Map<*, *>
                ?: throw IllegalArgumentException("Payload must be a Map.")

            val slot = payload["slot"] as? String ?: throw IllegalArgumentException("Missing slot.")
            val id = payload["id"] as? String ?: throw IllegalArgumentException("Missing id for close action.")

            var removed = false

            when (slot) {
                CoreUISlots.LEFT_SIDEBAR -> {
                    if (uiManager.leftSidebar?.id == id) {
                        uiManager.leftSidebar = null
                        removed = true
                    }
                }
                CoreUISlots.RIGHT_SIDEBAR -> {
                    if (uiManager.rightSidebar?.id == id) {
                        uiManager.rightSidebar = null
                        removed = true
                    }
                }
                CoreUISlots.POPUP -> {
                    if (uiManager.popup?.id == id) {
                        uiManager.popup = null
                        removed = true
                    }
                }
                CoreUISlots.TOOLBAR_TOP -> {
                    removed = uiManager.toolbarTop.removeAll { it.id == id }
                }
                CoreUISlots.TOOLBAR_BOTTOM -> {
                    removed = uiManager.toolbarBottom.removeAll { it.id == id }
                }
                CoreUISlots.COMPACT_TOP_BAR_LEFT -> {
                    removed = uiManager.compactTopBarLeft.removeAll { it.id == id }
                }
                CoreUISlots.COMPACT_TOP_BAR_RIGHT -> {
                    removed = uiManager.compactTopBarRight.removeAll { it.id == id }
                }
                CoreUISlots.CENTER -> {
                    val tabIndex = uiManager.centerTabs.indexOfFirst { it.id == id }
                    if (tabIndex != -1) {
                        uiManager.centerTabs.removeAt(tabIndex)
                        removed = true

                        // Handle focus switching if the closed tab was the active one
                        if (uiManager.activeTabId == id) {
                            if (uiManager.centerTabs.isNotEmpty()) {
                                // Fallback to the adjacent tab (or last tab)
                                val nextActiveIndex = tabIndex.coerceAtMost(uiManager.centerTabs.lastIndex)
                                val nextComponent = uiManager.centerTabs[nextActiveIndex]

                                uiManager.activeTabId = nextComponent.id

                                // Extract context to rebuild active text/titles
                                val contextMap = nextComponent.context.payload
                                uiManager.activeFileName = (contextMap["fileName"] as? String)
                                    ?: (contextMap["pluginName"] as? String)
                                            ?: nextComponent.id
                            } else {
                                // Reset when no tabs are left
                                uiManager.activeTabId = null
                                uiManager.activeFileName = null
                            }
                        }
                    }
                }
            }

            removed
        }

        // -------------------------------------------------------------------
        // updateTab — PROTECTED
        // Allows a plugin to update a tab's display info (e.g., after a file
        // rename). Payload keys:
        //   - oldTabId: the current tab identifier (file path used to look up
        //     the tab in centerTabs by matching context.payload.fileName)
        //   - newTabId: the new file path to display as the tab's fileName
        //   - newTitle: the short display name for the tab bar
        // -------------------------------------------------------------------
        kernel.registerCapability<Map<String, Any>, Unit>(
            name = "updateTab",
            visibility = CapabilityVisibility.PROTECTED
        ) { payload ->
            val oldTabId = payload["oldTabId"] as? String ?: return@registerCapability
            val newTabId = payload["newTabId"] as? String ?: return@registerCapability
            val newTitle = payload["newTitle"] as? String ?: return@registerCapability

            val idx = uiManager.centerTabs.indexOfFirst {
                it.id == oldTabId
            }
            if (idx == -1) return@registerCapability

            val tab = uiManager.centerTabs[idx]
            val updatedPayload = tab.context.payload + mapOf(
                "fileName" to newTabId,
                "title" to newTitle,
            )
            val updatedContext = tab.context.copy(payload = updatedPayload)
            val updatedTab = tab.copy(id = newTabId, context = updatedContext)
            uiManager.centerTabs[idx] = updatedTab

            if (uiManager.activeTabId == tab.id) {
                uiManager.activeTabId = newTabId
                uiManager.activeFileName = newTitle
            }
        }

        // Register dark theme schema
        // Settings plugin is guaranteed to be loaded (hard dependency)
        kernel.registerSettingSchema(
            SettingsSchema(
                pluginNamespace = "org.twonote.ui",
                localizedPluginName = localized(I18nKeys.interfaceName),
                entries = listOf(
                    SchemaEntry(
                        key = "darkTheme",
                        displayName = "Dark Mode",
                        type = SettingType.BOOLEAN,
                        description = "Toggle between dark and light mode",
                        uiHint = UIHint.TOGGLE,
                        defaultValue = null,  // null = follow system preference
                        localizedDisplayName = localized(I18nKeys.darkMode),
                        localizedDescription = localized(I18nKeys.darkModeDescription),
                    ),
                    SchemaEntry(
                        key = "colorTheme",
                        displayName = "Color Theme",
                        type = SettingType.ENUM,
                        description = "Switch between different color themes",
                        uiHint = UIHint.DROPDOWN,
                        defaultValue = AppTheme.DHBW,
                        options = listOf(AppTheme.DHBW.toString(), AppTheme.FOREST.toString()),
                        localizedDisplayName = localized(I18nKeys.colorTheme),
                        localizedDescription = localized(I18nKeys.colorThemeDescription),
                    ),
                    SchemaEntry(
                        key = "language",
                        displayName = "Language",
                        type = SettingType.ENUM,
                        description = "Switch display language",
                        uiHint = UIHint.DROPDOWN,
                        defaultValue = kernel.localeFlow.value,
                        options = I18nConfig.supportedLanguages,
                        localizedDisplayName = localized(I18nKeys.language),
                        localizedDescription = localized(I18nKeys.languageDescription),
                    )
                )
            )
        )

        // Subscribe to setting changes to react to language changes
        kernel.onSettingChanged<String>(
            namespace = "org.twonote.ui",
            key = "language"
        ) { newLang ->
            if (!newLang.isNullOrBlank()) {
                CoroutineScope(Dispatchers.Default).launch {
                    kernel.sendRequest<Unit>(
                        targetNamespace = "org.twonote.system",
                        action = "set_locale",
                        payload = newLang
                    )
                }
            }
        }

        // Subscribe to setting changes to react to dark theme changes
        kernel.onSettingChanged<Boolean>(
            namespace = "org.twonote.ui",
            key = "darkTheme"
        ) { value ->
            uiManager.darkTheme = value
        }

        // Subscribe to setting changes to react to color theme changes
        kernel.onSettingChanged<String>(
            namespace = "org.twonote.ui",
            key = "colorTheme"
        ) { value ->
            uiManager.appTheme = AppTheme.valueOf(value = value ?: AppTheme.DHBW.toString())
        }

        kernel.sendRequest<Unit>(
            targetNamespace = "org.twonote.system",
            action = "claim_root",
            payload = mapOf(
                "factory" to PluginUIFactory {
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        RootLayout(uiManager)
                    }
                }
            )
        )

        // Publish ready event to notify other plugins that UI is available
        // This allows Settings plugin to inject toolbar button without circular dependency
        kernel.publishEvent("org.twonote.ui.ready", Unit)
    }
}

