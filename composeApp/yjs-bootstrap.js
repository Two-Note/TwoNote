// Exposes yjs as globalThis.Yjs so Kotlin/WasmJS can access it via js("globalThis.Yjs.*").
// This file is a webpack ENTRY POINT (bundled by webpack, not inlined into webpack.config.js).
// It is prepended to config.entry.main by webpack.config.d/yjs-entry.js.
//
// Background: Kotlin/WasmJS compiles to ES modules (import-object.mjs). In browser,
// the generated `let require` stub is undefined — require('yjs') always throws.
// Solution: bundle yjs via this CJS entry (webpack resolves + bundles it),
// then expose it on globalThis so the wasm module can read it via js() shims.

const Yjs = require('yjs');
globalThis.Yjs = Yjs;

console.log('[TwoNote] Yjs bootstrap loaded, globalThis.Yjs =', typeof globalThis.Yjs);
