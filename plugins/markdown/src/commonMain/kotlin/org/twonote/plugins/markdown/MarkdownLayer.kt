package org.twonote.plugins.markdown

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.sendRequest
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.plugins.editor.models.LayerContext
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.plugins.editor.models.LayerPlugin
import org.twonote.api.models.LayerRegistrationResult
import org.twonote.api.models.LayerType
import org.twonote.plugins.editor.models.ModeDefinition

/**
 * StringCodecPlugin — registers the markdown String-based layer with the editor.
 */
@AutoPlugin
class StringCodecPlugin : Plugin {

    override val metadata = PluginMeta(
        name = "String Codec",
        description = "Simple String content layer plugin",
        namespace = "org.twonote.markdown",
        version = "1.0.0",
        capabilities = listOf("org.twonote.editor.registerLayer"),
        dependencies = listOf("org.twonote.editor@^1.0.0"),
        subscribedEvents = emptyList()
    )

    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.sendRequest<LayerRegistrationResult>(
            targetNamespace = "org.twonote.editor",
            action = "registerLayer",
            payload = mapOf("plugin" to StringMarkdownLayerPlugin()),
        )
    }
}

/**
 * StringMarkdownLayerPlugin — [LayerPlugin] for String-based markdown layers.
 *
 * Provides state serialization via [KSerializer] for [String], mode definitions,
 * and creates [MarkdownLayer] instances per editor session.
 */
class StringMarkdownLayerPlugin : LayerPlugin {
    override val localName = "markdown"
    override val displayName = "Markdown"
    override val layerType = LayerType.MAIN
    override val stateSerializer: KSerializer<*> = serializer<String>()
    override fun defaultState(): Any = ""
    override val modes = listOf(
        ModeDefinition(id = "edit", displayName = "Edit", iconName = "text")
    )
    override fun createInstance(instanceId: String, context: LayerContext): LayerInstance<*> =
        MarkdownLayer(instanceId, context)
}

/**
 * MarkdownLayer — a single-mode markdown editing layer holding [String] content.
 *
 * Each editor instance gets its own [MarkdownLayer] wired to the editor via
 * [LayerContext]. State is held in [LayerInstance.state] as a reactive Compose
 * [androidx.compose.runtime.mutableStateOf] delegate.
 *
 * Scroll synchronization with [LayerContext.scrollOffset]:
 * - Text scrolls internally via [verticalScroll] (phase 1)
 * - When [scrollOffset] exceeds the text's internal scroll max, the text box
 *   translates upward via [graphicsLayer] (phase 2) — keeps pen/markdown synced
 * - User text scrolls propagate to [scrollOffset] via [ScrollState.isScrollInProgress]
 *   guard to prevent feedback loops from programmatic [scrollTo] clamps
 */
class MarkdownLayer(
    instanceId: String,
    context: LayerContext
) : LayerInstance<String>(
    pluginId = "org.twonote.markdown:markdown",
    layerType = LayerType.MAIN,
    initialState = "",
    context = context
) {
    @Composable
    override fun Render() {
        val scrollOffset by context.scrollOffset.collectAsState()
        val activeModeId by context.activeModeId.collectAsState()
        val scrollState = remember { ScrollState(initial = 0) }

        // Internal max of the text box's verticalScroll
        val internalMax = scrollState.maxValue.coerceAtLeast(0)
        val extraTranslation = maxOf(0, scrollOffset - internalMax)

        // External → local: follow editor scrollOffset (clamped at internalMax by ScrollState)
        LaunchedEffect(scrollOffset) {
            scrollState.scrollTo(scrollOffset)
        }

        // Local → external: propagate user-initiated text scrolls to editor
        // isScrollInProgress is false during programmatic scrollTo, so clamped
        // values from the external→local sync don't create a feedback loop.
        LaunchedEffect(scrollState) {
            snapshotFlow { scrollState.value }
                .collect { value ->
                    if (scrollState.isScrollInProgress) {
                        context.updateScrollOffset(value)
                    }
                }
        }

        // Gesture layer — captures drag gestures for panning, but does not
        // consume pointer events so taps and text selection reach the editor.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (activeModeId == "org.twonote.markdown:markdown:edit") {
                        Modifier.pointerInput(activeModeId) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val ch = event.changes.firstOrNull { it.id == down.id }
                                    if (ch != null && ch.pressed) {
                                        val delta = ch.positionChange()
                                        context.updateScrollOffset(
                                            context.scrollOffset.value - delta.y.toInt()
                                        )
                                    }
                                } while (ch != null && ch.pressed)
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            // Content layer — translates when scrollOffset exceeds internal max
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = -extraTranslation.toFloat() }
            ) {
                MarkdownEditor(
                    content = state,
                    onContentChange = { state = it },
                    onContentHeightChanged = { context.reportContentHeight(it) },
                    scrollState = scrollState,
                )
            }
        }
    }
}
