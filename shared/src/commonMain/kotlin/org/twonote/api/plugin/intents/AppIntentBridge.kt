package org.twonote.shared.intents

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow

object AppIntentBridge {
    private val _intents = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 10)

    private var dispatcherInstalled = false

    /**
     * Called by platform entry points (web main, android deep-link, jvm loopback) to push
     * a raw callback URI into the host pipeline.
     */
    fun onIncomingIntent(rawUri: String) {
        _intents.tryEmit(rawUri)
    }

    /**
     * Registers the app host dispatcher exactly once.
     *
     * Plugins do not get direct read access to the intent stream; only the host app should
     * install this dispatcher before plugins are started.
     *
     * @return true if installation succeeded, false if a dispatcher was already installed.
     */
    fun installDispatchHandler(
        scope: CoroutineScope,
        handler: suspend (String) -> Unit,
    ): Boolean {
        if (dispatcherInstalled) return false
        dispatcherInstalled = true

        scope.launch {
            _intents.collect { rawUri ->
                handler(rawUri)
            }
        }

        return true
    }
}
