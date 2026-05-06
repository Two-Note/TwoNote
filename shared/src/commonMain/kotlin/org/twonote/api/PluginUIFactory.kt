package org.twonote.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * A flexible container for state and parameters passed to a plugin's UI components.
 *
 * @property payload A generic map of data provided by the kernel or the calling plugin.
 * Plugins should extract their required state from this map based on the specific context
 * in which their UI is being rendered.
 */
data class UIContext(val payload: Map<String, Any> = emptyMap())

/**
 * The core contract for all visual components provided by a plugin.
 *
 * Since TwoNote uses Jetpack Compose for its presentation layer, plugins expose
 * their user interfaces by implementing this factory. The kernel will invoke the
 * [Render] method within a valid Compose context when the UI needs to be displayed.
 */
fun interface PluginUIFactory {

    /**
     * Emits the Compose UI for this component.
     *
     * @param context The [UIContext] containing any state or parameters needed for this specific render pass.
     */
    @Composable
    fun Render(context: UIContext)
}

/**
 * A Compose `CompositionLocal` that provides ambient access to the active [TwoNoteKernel].
 *
 * This allows plugin UI components to seamlessly interact with the broader ecosystem
 * (like sending RPC requests or publishing events) directly from their `@Composable` functions,
 * without needing to pass the kernel manually through every layer of the UI tree.
 *
 * ### Example Usage
 * ```kotlin
 * @Composable
 * fun MyPluginScreen() {
 *     val kernel = LocalAppKernel.current
 *
 *     Button(onClick = { kernel.publishEvent("ui.button.clicked", Unit) }) {
 *         Text("Trigger Event")
 *     }
 * }
 * ```
 */
val LocalAppKernel = staticCompositionLocalOf<TwoNoteKernel> {
    error("No AppKernel provided!")
}
