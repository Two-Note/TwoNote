package org.twonote.twonote.intents

import org.twonote.kernel.CoreTwoNoteKernel

/**
 * Registers platform-specific implementations for
 * [org.twonote.shared.intents.BrowserIntentCapability.OPEN_WITH_REDIRECT].
 *
 * Must be called **before** [org.twonote.kernel.PluginManager.start] so that the
 * capability is available when plugins load.
 */
expect suspend fun installBrowserIntentHandling(kernel: CoreTwoNoteKernel)

