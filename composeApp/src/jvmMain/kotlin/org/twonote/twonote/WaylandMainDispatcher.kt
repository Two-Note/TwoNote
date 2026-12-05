package org.twonote.twonote

import javax.swing.SwingUtilities
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.internal.MainDispatcherFactory

/**
 * Holds the active Wayland event-loop dispatcher when [launchWaylandWindow] is running.
 * When `null` (AWT fallback or non-Linux), [WaylandMainDispatcher] falls back to Swing EDT.
 */
internal object WaylandMainDispatcherBridge {
    @Volatile
    var activeDispatcher: CoroutineDispatcher? = null
}

@OptIn(InternalCoroutinesApi::class)
internal class WaylandMainDispatcherFactory : MainDispatcherFactory {
    override val loadPriority: Int = 10

    override fun createDispatcher(allFactories: List<MainDispatcherFactory>): MainCoroutineDispatcher =
        WaylandMainDispatcher(isImmediate = false)
}

private class WaylandMainDispatcher(
    private val isImmediate: Boolean,
) : MainCoroutineDispatcher() {
    override val immediate: MainCoroutineDispatcher by lazy(LazyThreadSafetyMode.NONE) {
        if (isImmediate) this else WaylandMainDispatcher(isImmediate = true)
    }

    override fun isDispatchNeeded(context: CoroutineContext): Boolean {
        if (!isImmediate) return true
        val active = WaylandMainDispatcherBridge.activeDispatcher
        return if (active != null) true else !SwingUtilities.isEventDispatchThread()
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        val active = WaylandMainDispatcherBridge.activeDispatcher
        if (active != null) {
            active.dispatch(context, block)
        } else {
            SwingUtilities.invokeLater(block)
        }
    }
}
