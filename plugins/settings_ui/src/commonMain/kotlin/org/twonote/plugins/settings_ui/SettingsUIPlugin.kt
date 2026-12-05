package org.twonote.plugins.settings_ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.twonote.api.CoreUISlots
import org.twonote.api.LocalAppKernel
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.sendRequest
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
import org.twonote.components.ToolbarButton


/**
 * Settings UI plugin that provides the settings screen interface.
 * 
 * This plugin only reads settings and displays them in a UI.
 * It does not create or manage settings storage - that's handled by the Settings plugin.
 */
@AutoPlugin
class SettingsUIPlugin : Plugin {

    override val metadata = PluginMeta(
        name = "Settings UI",
        description = "Provides the settings screen user interface",
        namespace = "org.twonote.settings_ui",
        version = "1.0.0",
        dependencies = listOf("org.twonote.settings@^1.0.0", "org.twonote.ui@^1.0.0"),
        capabilities = listOf(
            "org.twonote.settings.*",  // Permission to read/write settings
            "org.twonote.ui.open",     // Permission to inject UI components
            "org.twonote.info.*",      // Permission to invoke info plugin
        ),
        contracts = listOf(org.twonote.api.contracts.CoreContracts.SETTINGS_UI),
    )

    override suspend fun load(kernel: TwoNoteKernel) {
        injectToolbarButton(kernel)
    }

    /**
     * Injects the settings toolbar button into the UI plugin.
     * Opens the settings screen when clicked.
     */
    private suspend fun injectToolbarButton(kernel: TwoNoteKernel) {
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.TOOLBAR_BOTTOM,
                "id" to "twonote-settings-toolbar-button",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        val scope = rememberCoroutineScope()
                        val translations = rememberPluginTranslations()
                        ToolbarButton(
                            onClick = {
                                // Open settings in center tab
                                scope.launch {
                                    kernel.sendRequest<Boolean>(
                                        targetNamespace = "org.twonote.ui",
                                        action = "open",
                                        payload = mapOf(
                                            "slot" to CoreUISlots.CENTER,
                                            "id" to "twonote-settings-tab",
                                            "factory" to PluginUIFactory { tabCtx ->
                                                CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                                                    SettingsScreen(context = tabCtx)
                                                }
                                            },
                                            "payload" to mapOf(
                                                "title" to localized(I18nKeys.settingsTitle)
                                            )
                                        )
                                    )
                                }
                            },
                            iconName = "settings",
                            tooltip = translations[I18nKeys.settingsTitle],
                        )
                    }
                }
            )
        )
    }
}
