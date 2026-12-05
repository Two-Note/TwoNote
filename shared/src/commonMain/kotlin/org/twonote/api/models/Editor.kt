package org.twonote.api.models

import kotlinx.serialization.Serializable
import org.twonote.api.i18n.LocalizedString

/**
 * Request payload for opening a file in the editor.
 *
 * Sent to the `org.twonote.editor.open` PROTECTED capability.
 *
 * @property filePath Relative path to the file within the workspace.
 * @property displayName Optional display name for the tab (defaults to the file name).
 */
@Serializable
data class EditorOpenRequest(
    val filePath: String,
    val displayName: String? = null,
)

/**
 * Request payload for changing the active mode of an editor session.
 *
 * Sent to the `org.twonote.editor.changeMode` PUBLIC capability.
 *
 * @property instanceId An editor session ID or file path identifying the target session.
 * @property modeId The scoped mode ID to activate (e.g., `"org.twonote.editor.markdown:edit"`).
 */
@Serializable
data class ModeChangeRequest(
    val instanceId: String,
    val modeId: String,
)

/**
 * Result returned by the `org.twonote.editor.registerLayer` PROTECTED capability.
 *
 * @property success Whether the layer plugin was successfully registered.
 */
@Serializable
data class LayerRegistrationResult(
    val success: Boolean,
)

/**
 * Which visual layer a plugin occupies in the editor stack.
 *
 * - [BACKGROUND]: Behind the main content (e.g., grid/rule lines, colors).
 * - [MAIN]: The primary editing surface (e.g., markdown, canvas).
 * - [OVERLAY]: Rendered on top of everything else (e.g., tooltips, popups).
 */
@Serializable
enum class LayerType {
    BACKGROUND,
    MAIN,
    OVERLAY
}

/**
 * Public info about a registered layer plugin, returned by `getAvailableLayers`.
 *
 * @property pluginId Full plugin identifier (`"namespace:localName"`), used when
 *                    calling `createDocument`.
 * @property namespace The kernel-verified namespace of the registering plugin.
 * @property layerType Which layer slot this plugin occupies.
 * @property displayName Human-readable name for display purposes.
 * @property localizedDisplayName Optional localized display name resolved at render time.
 */
@Serializable
data class LayerPluginInfo(
    val pluginId: String,
    val namespace: String,
    val layerType: LayerType,
    val displayName: String,
    val localizedDisplayName: LocalizedString? = null,
)

/**
 * Request payload for creating a new editor document.
 *
 * Sent to the `org.twonote.editor.createDocument` PROTECTED capability.
 * The caller supplies a file path and the plugin IDs of the layers to include.
 * At least one layer with [LayerType.MAIN] is required.
 *
 * @property filePath Relative path to the file within the workspace.
 * @property layers Plugin IDs (e.g., `"org.twonote.markdown:markdown"`) of the
 *                  layers to include in the new document.
 */
@Serializable
data class CreateDocumentRequest(
    val filePath: String,
    val layers: List<String>,
)
