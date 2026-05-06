package org.twonote.kernel

import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.TwoNoteKernel

/**
 * A kernel-level decorator that supervises a [Plugin] and tracks its lifecycle state.
 *
 * The `TrustedPluginWrapper` acts as a proxy between the [TwoNoteKernel] and the
 * raw plugin implementation. It ensures that the [state] of a plugin is always
 * accurately reflected in the kernel's registry, even if the plugin throws an
 * unexpected exception during lifecycle transitions.
 *
 * @property delegate The actual plugin implementation provided by the developer.
 * @property metadata The validated manifest associated with the [delegate].
 */
internal class TrustedPluginWrapper(
    private val delegate: Plugin,
    override val metadata: PluginMeta
) : Plugin {
    /**
     * The current lifecycle status of the plugin.
     * Defaults to [PluginState.REGISTERED].
     */
    var state: PluginState = PluginState.REGISTERED

    /**
     * Attempts to initialize the plugin.
     * Transitions state to [PluginState.STARTING], then [PluginState.ACTIVE] on success.
     *
     * @throws Exception if the [delegate] fails to load, moving the state to [PluginState.FAILED].
     */
    override suspend fun load(kernel: TwoNoteKernel) {
        state = PluginState.STARTING
        try {
            delegate.load(kernel)
            state = PluginState.ACTIVE
        } catch (e: Exception) {
            state = PluginState.FAILED
            throw e
        }
    }

    override fun unload() {
        delegate.unload()
        state = PluginState.REGISTERED
    }

    override fun suspend() {
        delegate.suspend()
        state = PluginState.SUSPENDED
    }

    override fun resume() {
        try {
            delegate.resume()
            state = PluginState.ACTIVE
        } catch (e: Exception) {
            state = PluginState.FAILED
            throw e
        }
    }
}

/**
 * Represents the internal health and readiness status of a plugin.
 */
internal enum class PluginState {
    /** The plugin is recognized by the kernel but [Plugin.load] has not yet been called. */
    REGISTERED,

    /** [Plugin.load] is currently executing. */
    STARTING,

    /** The plugin is fully initialized and authorized to participate in the ecosystem. */
    ACTIVE,

    /** An unhandled exception occurred during [Plugin.load] or [Plugin.resume]. */
    FAILED,

    /** The plugin has been temporarily paused and should not be executing background tasks. */
    SUSPENDED
}
