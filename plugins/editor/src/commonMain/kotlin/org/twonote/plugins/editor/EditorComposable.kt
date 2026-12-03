package org.twonote.plugins.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import org.twonote.plugins.editor.models.LayerContext
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.api.models.LayerType

/**
 * Render order for layer types: BACKGROUND first, then MAIN, then OVERLAY.
 * Layers of the same type preserve their registration (list insertion) order.
 */
private val layerRenderOrder = listOf(LayerType.BACKGROUND, LayerType.MAIN, LayerType.OVERLAY)

/**
 * Multi-layer editor composable that renders [EditorSession.layers] in
 * strict type order (BACKGROUND → MAIN → OVERLAY).
 *
 * Each layer is rendered inside a [Box] with a stable `key("layer-${instance.pluginId}")`
 * for identity preservation across recompositions.
 *
 * Focus is routed to the layer whose [LayerInstance.pluginId] matches the
 * prefix (everything before the last `:`) of the session's [EditorSession.activeModeId].
 *
 * A [LayerContext] implementation is created per layer, backed by session state
 * and a per-layer [FocusRequester]. The context exposes [LayerContext.filePath]
 * directly from [EditorSession.filePath] for resource path resolution. The session
 * lifecycle is owned by [EditorManager]; this composable only cleans up transient
 * local state.
 *
 * @param session The editor session providing layers, active mode, and zombie data.
 */
@Composable
fun EditorComposable(
    session: EditorSession,
) {
    val translations = rememberPluginTranslations()
    val layers = session.layers
    val activeModeId by session.activeModeId.collectAsState()

    // Stable keys derived from current layer identities — only changes when
    // layers are added or removed, not on unrelated recompositions.
    val layerKeys = remember(layers.size) {
        layers.map { it.pluginId }.toList()
    }

    // FocusRequesters and LayerContexts keyed by pluginId, recreated only
    // when the layer set changes.
    val focusRequesters = remember(layerKeys) {
        layers.associate { it.pluginId to FocusRequester() }.toMutableMap()
    }

    val layerContexts = remember(layerKeys) {
        layers.associate { instance ->
            instance.pluginId to object : LayerContext {
                override val instanceId: String = session.sessionId
                override val filePath: String get() = session.filePath
                override val activeModeId: StateFlow<String> = session.activeModeId.asStateFlow()
                override val isReadOnly: StateFlow<Boolean> = MutableStateFlow(false)
                override val scrollOffset: StateFlow<Int> = session.scrollOffset.asStateFlow()
                override val viewportHeight: StateFlow<Int> = session.viewportHeight.asStateFlow()
                override fun requestFocus() {
                    focusRequesters[instance.pluginId]?.requestFocus()
                }
                override fun dispatchModeChange(newMode: String) {
                    session.activeModeId.value = newMode
                }
                override fun updateScrollOffset(offset: Int) {
                    session.setScrollOffset(offset)
                }
                override fun queryLayerState(globalLayerId: String): String? {
                    return session.zombieLayerData[globalLayerId]
                }
                override fun reportContentHeight(height: Int) {
                    session.layerContentHeights[instance.pluginId] = height
                    session.contentHeight.value = session.layerContentHeights.values.maxOrNull() ?: 0
                }
            }
        }.toMutableMap()
    }

    // Determine which layer plugin owns the active mode.
    // The activeModeId convention is "$pluginId:$modeId" (e.g., "org.twonote.editor:markdown:edit").
    // Extract the pluginId as everything before the last ':'.
    val focusedPluginId = remember(activeModeId) {
        val lastColon = activeModeId.lastIndexOf(':')
        if (lastColon > 0) activeModeId.substring(0, lastColon) else null
    }

    // Route focus to the layer matching the active mode's parent pluginId.
    LaunchedEffect(focusedPluginId) {
        if (focusedPluginId != null) {
            focusRequesters[focusedPluginId]?.requestFocus()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { size -> session.viewportHeight.value = size.height }
        ) {
            if (layers.isNotEmpty()) {
                // Render layers in strict type order: BACKGROUND → MAIN → OVERLAY.
                // Within each type, layers preserve their registration (insertion) order.
                // Each layer handles scroll offset internally via context.scrollOffset.
                layerRenderOrder.forEach { layerType ->
                    layers.filter { it.layerType == layerType }.forEach { instance ->
                        key("layer-${instance.pluginId}") {
                            Box(
                                modifier = Modifier.fillMaxSize().then(
                                    if (instance.pluginId == focusedPluginId) {
                                        Modifier.focusRequester(
                                            focusRequesters[instance.pluginId]!!
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                            ) {
                                instance.Render()
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = translations[I18nKeys.waitingForLayerPlugins],
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // Clamp scroll offset when content/viewport height shrinks
    LaunchedEffect(session) {
        combine(session.contentHeight, session.viewportHeight) { contentH, viewportH ->
            contentH to viewportH
        }.collect { (contentH, viewportH) ->
            val margin = (viewportH * 0.1f).toInt().coerceAtLeast(1)
            val maxScroll = maxOf(0, contentH - margin)
            if (session.scrollOffset.value > maxScroll) {
                session.scrollOffset.value = maxScroll
            }
        }
    }
}
