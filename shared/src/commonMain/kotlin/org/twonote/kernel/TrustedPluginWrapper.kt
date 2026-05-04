package org.twonote.kernel

import org.twonote.shared.Plugin
import org.twonote.shared.PluginMeta
import org.twonote.shared.TwoNoteKernel

class TrustedPluginWrapper(
    private val delegate: Plugin,
    override val metadata: PluginMeta
) : Plugin {
    var state: PluginState = PluginState.REGISTERED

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

enum class PluginState {
    REGISTERED,
    STARTING,
    ACTIVE,
    FAILED,
    SUSPENDED
}
