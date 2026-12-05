package org.twonote.plugins.sync

import kotlinx.browser.window

internal actual val defaultSyncServerUrl: String
    get() = window.location.origin
