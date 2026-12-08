package org.twonote.plugins.markdown

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import org.twonote.api.CoreUISlots
import org.twonote.api.LocalAppKernel
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.onSettingChanged
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileEvent
import org.twonote.api.models.LayerRegistrationResult
import org.twonote.api.models.LayerType
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.plugins.editor.models.LayerContext
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.plugins.editor.models.LayerPlugin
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
        capabilities = listOf(
            "org.twonote.editor.registerLayer",
            "org.twonote.io.workspace.readBytes",
            "org.twonote.io.workspace.writeBytes",
        ),
        dependencies = listOf("org.twonote.editor@^1.0.0"),
        subscribedEvents = listOf("org.twonote.ui.setting.changed", "file_changed")
    )

    /** Tracks the current dark-theme setting for preview syntax highlighting. */
    var darkTheme by mutableStateOf(true)

    /**
     * Registers the markdown layer with the editor plugin and subscribes to dark-theme changes.
     *
     * On failure, the plugin load is aborted but layer renderers already registered persist.
     */
    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.sendRequest<LayerRegistrationResult>(
            targetNamespace = "org.twonote.editor",
            action = "registerLayer",
            payload = mapOf("plugin" to StringMarkdownLayerPlugin(kernel)),
        )
        kernel.subscribe<FileEvent>("file_changed") {
            TocState.refreshSignal.tryEmit(Unit)
        }
        kernel.onSettingChanged<Boolean>(
            namespace = "org.twonote.ui",
            key = "darkTheme"
        ) { value ->
            darkTheme = value ?: true
        }
    }
}

/**
 * StringMarkdownLayerPlugin — [LayerPlugin] for String-based markdown layers.
 *
 * Provides state serialization via [KSerializer] for [String], mode definitions,
 * and creates [MarkdownLayer] instances per editor session.
 */
class StringMarkdownLayerPlugin(
    private val pluginKernel: TwoNoteKernel? = null,
) : LayerPlugin {
    override val localName = "markdown"
    override val displayName = "Markdown"
    override val localizedDisplayName = localized(I18nKeys.pluginName)
    override val layerType = LayerType.MAIN
    override val stateSerializer: KSerializer<*> = serializer<String>()
    override fun defaultState(): Any = ""
    override val modes = listOf(
        ModeDefinition(id = "edit", displayName = "Edit", iconName = "text"),
    )

    /**
     * Returns a new [MarkdownLayer] wired to the given [context].
     * @suppress — called by the editor plugin's layer factory.
     */
    override fun createInstance(instanceId: String, context: LayerContext): LayerInstance<*> =
        MarkdownLayer(context, pluginKernel)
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
    context: LayerContext,
    private val pluginKernel: TwoNoteKernel? = null,
) : LayerInstance<String>(
    pluginId = "org.twonote.markdown:markdown",
    layerType = LayerType.MAIN,
    initialState = "",
    context = context
) {
    /**
     * Renders the markdown layer — either a raw-text editor or a rendered preview.
     *
     * Edit mode shows a monospace [BasicTextField] with syntax highlighting.
     * Preview mode renders styled markdown via [MarkdownPreview], resolving local
     * images through the workspace IO plugin.
     *
     * Scrolling is synchronized with [context.scrollOffset]: the text box scrolls
     * internally up to its max, then the entire content box translates via
     * [graphicsLayer] for the overflow, keeping pen and markdown layers aligned.
     */
    @Composable
    override fun Render() {
        val scrollOffset by context.scrollOffset.collectAsState()
        val panOffsetX by context.panOffsetX.collectAsState()
        val zoomScale by context.zoomScale.collectAsState()
        val viewportHeight by context.viewportHeight.collectAsState()
        val density = LocalDensity.current.density
        val noteParentDir = remember(context.filePath) {
            val dir = context.filePath.substringBeforeLast("/", missingDelimiterValue = "")
            if (dir.isEmpty()) null else dir
        }

        val kernel = pluginKernel ?: LocalAppKernel.current

        // Register TOC panel in the right sidebar on mount
        LaunchedEffect(context.instanceId) {
            kernel.sendRequest<Boolean>(
                targetNamespace = "org.twonote.ui",
                action = "open",
                payload = mapOf(
                    "slot" to CoreUISlots.RIGHT_SIDEBAR,
                    "id" to "twonote-markdown-toc",
                    "factory" to PluginUIFactory { TocPanel() }
                )
            )
        }

        // Extract headings once state has loaded and on content/file changes
        LaunchedEffect(context.instanceId) {
            snapshotFlow { state }.first { it.isNotEmpty() }
            TocState.isMarkdownFileOpen.value = true
            TocState.headings.value = extractHeadings(state)
        }
        LaunchedEffect(state) {
            if (state.isNotEmpty()) {
                TocState.headings.value = extractHeadings(state)
            }
        }
        LaunchedEffect(context.instanceId) {
            TocState.refreshSignal.collect {
                TocState.headings.value = extractHeadings(state)
            }
        }

        // Clear headings and mark file as closed when this layer leaves the tree
        DisposableEffect(Unit) {
            onDispose {
                TocState.headings.value = emptyList()
                TocState.isMarkdownFileOpen.value = false
            }
        }

        // Fixed-width 800.dp document column positioned & scaled inside the shared 2D viewport
        CompositionLocalProvider(LocalAppKernel provides kernel) {
            Box(modifier = Modifier.fillMaxSize()) {
                LiveMarkdownEditor(
                    content = state,
                    onContentChange = { state = it },
                    scrollOffsetPx = scrollOffset,
                    zoomScale = zoomScale,
                    viewportHeightPx = viewportHeight,
                    onScrollOffsetChange = { context.updateScrollOffset(it) },
                    onContentHeightChanged = { context.reportContentHeight(it) },
                    onAnchorsChanged = { context.reportAnchors(it) },
                    noteParentDir = noteParentDir,
                    modifier = Modifier
                        .wrapContentWidth(unbounded = true, align = Alignment.Start)
                        .width(800.dp)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = -(panOffsetX * density * zoomScale)
                        },
                )
            }
        }
    }
}
