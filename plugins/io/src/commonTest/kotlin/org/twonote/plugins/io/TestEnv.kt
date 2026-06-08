package org.twonote.plugins.io

/**
 * Initializes the test environment for the current platform.
 *
 * On Android, this sets [org.twonote.api.__androidRootTestOnly] to a test path
 * so that [org.twonote.api.HostEnv] operations succeed without requiring
 * [org.twonote.api.initAndroidEnv].
 *
 * No-op on all other platforms (JVM, JS, WASM).
 */
expect fun initTestHostEnv()
