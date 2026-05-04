package org.twonote.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

data class UIContext(val payload: Map<String, Any> = emptyMap())

fun interface PluginUIFactory {
    @Composable
    fun Render(context: UIContext)
}

val LocalAppKernel = staticCompositionLocalOf<TwoNoteKernel> {
    error("No AppKernel provided!")
}
