package org.twonote.plugins.io

actual fun initTestHostEnv() {
    // No initialization needed for WASM target.
    // HostEnv works without explicit setup on WASM.
}
