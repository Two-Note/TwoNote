package org.twonote.plugins.editor

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import org.twonote.components.ToolbarButton
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.plugins.editor.models.ModeDefinition

/**
 * A reactive editor toolbar that renders plugin mode buttons and
 * [ContextualToolbarUI] from the active layer instance.
 *
 * Plugin modes are built by pairing each [EditorSession.layers] entry with its
 * registered [org.twonote.plugins.editor.models.LayerPlugin] via
 * [LayerRegistry.getPluginByPluginId].
 *
 * The active mode is highlighted with [MaterialTheme.colorScheme.primary];
 * inactive modes use [MaterialTheme.colorScheme.onSurfaceVariant].
 *
 * When a mode button is clicked, [EditorSession.activeModeId] is updated to the
 * scoped mode ID.
 *
 * @param session The editor session owning layers and active mode state.
 * @param layerRegistry Registry for looking up [LayerPlugin] instances.
 * @param modifier Optional [Modifier] applied to the root [Row].
 */
@Composable
fun EditorToolbarComposable(
    session: EditorSession,
    layerRegistry: LayerRegistry,
    modifier: Modifier = Modifier,
) {
    val activeModeId by session.activeModeId.collectAsState()
    val translations = rememberPluginTranslations()

    val availableModes = remember { mutableStateOf<List<ModeEntry>>(emptyList()) }
    LaunchedEffect(session.layers.toList(), layerRegistry) {
        availableModes.value = session.layers.flatMap { instance ->
            val plugin = layerRegistry.getPluginByPluginId(instance.pluginId)
            plugin?.modes?.map { mode ->
                ModeEntry(mode = mode, instance = instance, pluginId = instance.pluginId)
            } ?: emptyList()
        }
    }

    val pluginModeCounts = remember(availableModes.value) {
        availableModes.value.groupBy { it.pluginId }.mapValues { it.value.size }
    }

    availableModes.value.forEach { entry ->
        val scopedId = "${entry.pluginId}:${entry.mode.id}"
        val isActive = if ((pluginModeCounts[entry.pluginId] ?: 1) == 1) {
            scopedId == activeModeId || activeModeId.startsWith("${entry.pluginId}:")
        } else {
            scopedId == activeModeId
        }
        val modeKey = when (entry.mode.id.lowercase()) {
            "edit" -> I18nKeys.edit
            "draw" -> I18nKeys.draw
            "erase" -> I18nKeys.erase
            "lasso" -> I18nKeys.lasso
            "text" -> I18nKeys.text
            "pen" -> I18nKeys.pen
            "eraser" -> I18nKeys.eraser
            else -> when (entry.mode.iconName?.lowercase()) {
                "text" -> I18nKeys.text
                "pen" -> I18nKeys.pen
                "eraser" -> I18nKeys.eraser
                "lasso" -> I18nKeys.lasso
                else -> null
            }
        }
        val tooltipText = if (modeKey != null) translations[modeKey] else entry.mode.displayName

        ToolbarButton(
            onClick = { session.activeModeId.value = scopedId },
            iconName = entry.mode.iconName ?: "",
            selected = isActive,
            tooltip = tooltipText,
        )
    }
    val activeEntry = availableModes.value.firstOrNull { entry ->
        "${entry.pluginId}:${entry.mode.id}" == activeModeId
    }
    if (activeEntry != null && activeEntry.instance != null) {
        activeEntry.instance.ContextualToolbarUI()
    }

    // Always render contextual toolbar UI for background layers
    session.layers.filter { it.layerType == org.twonote.api.models.LayerType.BACKGROUND }.forEach { instance ->
        key("background-toolbar-${instance.pluginId}") {
            instance.ContextualToolbarUI()
        }
    }
}

/**
 * Binds a [ModeDefinition] to a [LayerInstance] and [pluginId].
 *
 * @property mode The mode definition.
 * @property instance The layer instance that provides this mode.
 * @property pluginId The scoped identifier (e.g. `"namespace:localName"`).
 */
internal data class ModeEntry(
    val mode: ModeDefinition,
    val instance: LayerInstance<*>?,
    val pluginId: String,
)
