package org.twonote.plugins.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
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

    val availableModes = remember { mutableStateOf<List<ModeEntry>>(emptyList()) }
    LaunchedEffect(session.layers.toList(), layerRegistry) {
        availableModes.value = session.layers.flatMap { instance ->
            val plugin = layerRegistry.getPluginByPluginId(instance.pluginId)
            plugin?.modes?.map { mode ->
                ModeEntry(mode = mode, instance = instance, pluginId = instance.pluginId)
            } ?: emptyList()
        }
    }

    BoxWithConstraints(modifier = modifier) {
        val isNarrow = maxWidth < 120.dp

        if (isNarrow) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                availableModes.value.forEach { entry ->
                    val scopedId = "${entry.pluginId}:${entry.mode.id}"
                    val isActive = scopedId == activeModeId
                    val tint = if (isActive) MaterialTheme.colorScheme.primary
                               else MaterialTheme.colorScheme.onSurfaceVariant
                    IconButton(onClick = { session.activeModeId.value = scopedId }) {
                        if (entry.mode.iconName != null) {
                            AppSvgIcon(name = entry.mode.iconName, size = IconSize.LARGE_DESKTOP, tint = tint)
                        }
                    }
                }
                val activeEntry = availableModes.value.firstOrNull { entry ->
                    "${entry.pluginId}:${entry.mode.id}" == activeModeId
                }
                if (activeEntry != null && activeEntry.instance != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    activeEntry.instance.ContextualToolbarUI()
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                availableModes.value.forEach { entry ->
                    val scopedId = "${entry.pluginId}:${entry.mode.id}"
                    val isActive = scopedId == activeModeId
                    val tint = if (isActive) MaterialTheme.colorScheme.primary
                               else MaterialTheme.colorScheme.onSurfaceVariant
                    IconButton(onClick = { session.activeModeId.value = scopedId }) {
                        if (entry.mode.iconName != null) {
                            AppSvgIcon(name = entry.mode.iconName, size = IconSize.LARGE_DESKTOP, tint = tint)
                        }
                    }
                }
                val activeEntry = availableModes.value.firstOrNull { entry ->
                    "${entry.pluginId}:${entry.mode.id}" == activeModeId
                }
                if (activeEntry != null && activeEntry.instance != null) {
                    Spacer(modifier = Modifier.width(16.dp))
                    activeEntry.instance.ContextualToolbarUI()
                }
            }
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
