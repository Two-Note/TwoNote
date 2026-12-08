@file:OptIn(ExperimentalSerializationApi::class)

package org.twonote.plugins.editor.models

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import org.twonote.api.i18n.LocalizedString
import org.twonote.api.models.LayerType
import org.twonote.api.models.LayerPluginInfo

/**
 * A layer plugin that registers with the editor to provide per-instance rendering
 * and serialization for a specific layer type (BACKGROUND, MAIN, or OVERLAY).
 *
 * Layer plugins implement this interface and register themselves via the editor's
 * `registerLayer` capability. The editor calls [createInstance] for each open
 * editor instance to obtain a [LayerInstance] that holds per-instance state.
 *
 * @property localName Short identifier within the plugin namespace (e.g., "markdown", "pen").
 * @property displayName Human-readable name for display purposes.
 * @property layerType Which layer slot this plugin occupies.
 * @property stateSerializer [KSerializer] for the concrete state type serialization.
 * @property modes Mode definitions for the toolbar of this plugin.
 */
interface LayerPlugin {
    val localName: String
    val displayName: String
    val localizedDisplayName: LocalizedString? get() = null
    val layerType: LayerType
    val stateSerializer: KSerializer<*>
    val modes: List<ModeDefinition>

    /**
     * Returns the default state for a new instance of this layer.
     * Returns [Any] because the concrete type is erased at the kernel boundary.
     */
    fun defaultState(): Any

    /**
     * Creates a new [LayerInstance] for the given editor [instanceId].
     *
     * Called once per editor instance when the instance is created. The returned
     * [LayerInstance] holds all per-instance state and is used for rendering,
     * serialization, and cleanup.
     *
     * @param instanceId Unique identifier for this editor instance.
     * @param context Sandbox for accessing editor services (mode, focus, etc.).
     */
    fun createInstance(instanceId: String, context: LayerContext): LayerInstance<*>
}

/**
 * Per-editor-instance state and rendering for a layer plugin.
 *
 * Created by [LayerPlugin.createInstance] for each open editor instance.
 * Encapsulates all instance-specific state and provides lifecycle callbacks.
 *
 * @param T The concrete state type, serialized via [LayerPlugin.stateSerializer].
 * @property pluginId The plugin identifier (e.g., "namespace:localName").
 * @property state The reactive state observed by Compose.
 * @property context Sandbox for controlled access to editor services.
 */
abstract class LayerInstance<T : Any>(
    val pluginId: String,
    val layerType: LayerType,
    initialState: T,
    protected val context: LayerContext
) {
    /**
     * The reactive state of this layer instance.
     * Changes are observed automatically by Compose.
     */
    var state: T by mutableStateOf(initialState)
        protected set

    /**
     * Composable that renders the layer's UI.
     *
     * Called by the editor during composition to render the layer content.
     * The active mode is accessed via [LayerContext.activeModeId].
     */
    @Composable
    abstract fun Render()

    /**
     * Optional composable rendered in the editor toolbar when this layer is active.
     *
     * Override to provide mode-specific toolbar controls (e.g., color picker for pen).
     */
    @Composable
    open fun ContextualToolbarUI() {}

    /** Called when this layer instance gains keyboard/input focus. */
    open fun onFocusGained() {}

    /** Called when this layer instance loses keyboard/input focus. */
    open fun onFocusLost() {}

    /** Called when the layer instance is disposed (editor closes). */
    open fun onDispose() {}

    /** Called when the file path changes (e.g., rename, save-as). */
    open fun onFilePathChanged(newPath: String) {}

    /**
     * Internal helper for restoring state from decoded data during document loading.
     *
     * Called by [org.twonote.plugins.editor.EditorPlugin] after creating instances
     * with decoded frontmatter data. The [value] must be of type [T] — guaranteed
     * by the caller which uses [LayerPlugin.stateSerializer] matching this instance's
     * type parameter.
     *
     * This is the bridge between the erased [LayerPlugin.stateSerializer] (KSerializer<*>)
     * and the concrete [state] setter. The unchecked cast is safe because the caller
     * uses the same [LayerPlugin.stateSerializer] that produced this instance's type [T].
     */
    @Suppress("UNCHECKED_CAST")
    internal fun restoreStateFromDecoded(value: Any) {
        state = value as T
    }
}

/**
 * Mode definition for a layer plugin.
 *
 * @property id Unique mode identifier within the plugin.
 * @property displayName Human-readable name for display purposes.
 * @property iconName Optional SVG icon name (without `.svg` extension).
 */
data class ModeDefinition(
    val id: String,
    val displayName: String,
    val iconName: String? = null,
)


data class EditorDocument(
    val frontmatter: FrontmatterData,
    val body: String,
    val meta: FrontmatterMeta = FrontmatterMeta(),
)

/**
 * JSON frontmatter stored at the top of an editor file.
 *
 * Uses a map keyed by plugin ID (namespace:localName):
 *
 * ```json
 * {
 *   "org.twonote.editor.markdown": { "content": "# Hello" },
 *   "org.twonote.editor.grid": { "color": "#eee" }
 * }
 * ```
 */
@Serializable
data class FrontmatterData(
    val layers: Map<String, FrontmatterLayer> = emptyMap(),
)

@Serializable
data class FrontmatterLayer(
    val plugin: String,
    val data: Map<String, JsonElement>? = null,
)

/**
 * Metadata about an editor document.
 *
 * @property main_layer The pluginId of the primary layer for this document.
 */
@Serializable
data class FrontmatterMeta(
    val main_layer: String? = null,
)

/**
 * Spatial anchor published by a `BACKGROUND` or `MAIN` layer so `OVERLAY`
 * layers (such as the pen layer) can attach content to document elements.
 *
 * All coordinates are in logical `dp` in document space (before pan/scroll/zoom).
 *
 * @property id Unique anchor identifier (e.g. `"b0"` for markdown block 0, `"pdf:page-0"` for PDF page 0).
 * @property topYDp Vertical position of the anchor's top edge in logical `dp`.
 * @property heightDp Height of the anchored element in logical `dp`.
 * @property index Sequential block/page index within its source layer (used to normalize IDs on save).
 * @property isFixedPage True for fixed-page anchors (e.g. PDF pages) that take priority over reflowable text anchors.
 */
data class LayoutAnchor(
    val id: String,
    val topYDp: Float,
    val heightDp: Float,
    val index: Int = 0,
    val isFixedPage: Boolean = false,
)


