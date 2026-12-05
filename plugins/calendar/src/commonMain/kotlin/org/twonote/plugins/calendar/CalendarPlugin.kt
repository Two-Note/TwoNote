package org.twonote.plugins.calendar

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import org.twonote.api.CoreUISlots
import org.twonote.api.LocalAppKernel
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.registerSettingSchema
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.SchemaEntry
import org.twonote.api.models.SettingType
import org.twonote.api.models.SettingsSchema
import org.twonote.api.models.UIHint
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
import org.twonote.components.ToolbarButton


/**
 * Auto-registered plugin that adds a calendar view to the TwoNote toolbar and center tab.
 */
@AutoPlugin
class CalendarPlugin : Plugin {
    override val metadata = PluginMeta(
        name = "Calendar",
        description = "Calendar plugin for TwoNote",
        namespace = "org.twonote.calendar",
        version = "1.0.0",
        capabilities = listOf(
            "org.twonote.ui.open",
            "org.twonote.io.global.read",
            "org.twonote.io.global.write",
        ),
        dependencies = listOf(
            "org.twonote.ui@^1.0.0",
            "org.twonote.settings@^1.0.0",
            "org.twonote.io@^1.0.0",
        ),
        contracts = listOf(org.twonote.api.contracts.CoreContracts.CALENDAR),
    )


    /**
     * Registers the iCal URL setting and adds the calendar button to the bottom toolbar.
     * Clicking the button opens [CalendarScreen] in the center UI slot.
     */
    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.registerSettingSchema(
            SettingsSchema(
                pluginNamespace = "org.twonote.calendar",
                localizedPluginName = localized(I18nKeys.calendar),
                entries = listOf(
                    SchemaEntry(
                        key = "icalUrl",
                        displayName = "iCal URL",
                        type = SettingType.STRING,
                        description = "iCal URL for calendar events",
                        uiHint = UIHint.TEXT_FIELD,
                        localizedDisplayName = localized(I18nKeys.icalUrl),
                        localizedDescription = localized(I18nKeys.calendarSetupDescription),
                    )
                )
            )
        )

        // Add calendar button to toolbar bottom
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.TOOLBAR_BOTTOM,
                "id" to "twonote-calendar-toolbar-button",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        val scope = rememberCoroutineScope()
                        val translations = rememberPluginTranslations()
                        ToolbarButton(
                            onClick = {
                                // Open calendar in center tab
                                scope.launch {
                                    kernel.sendRequest<Boolean>(
                                        targetNamespace = "org.twonote.ui",
                                        action = "open",
                                        payload = mapOf(
                                            "slot" to CoreUISlots.CENTER,
                                            "id" to "twonote-calendar-tab",
                                            "factory" to PluginUIFactory { tabCtx ->
                                                CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                                                    CalendarScreen(context = tabCtx)
                                                }
                                            },
                                            "payload" to mapOf(
                                                "title" to localized(I18nKeys.calendar)
                                            )
                                        )
                                    )
                                }
                            },
                            iconName = "calendar",
                            tooltip = translations[I18nKeys.calendar],
                        )
                    }
                }
            )
        )
    }

}
