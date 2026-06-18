// Exposes pdfjs-dist as globalThis.pdfjsLib so Kotlin/WasmJS can access it
// via js("globalThis.pdfjsLib.*").
// This file is a webpack ENTRY POINT (bundled by webpack, not inlined into webpack.config.js).
// It is prepended to config.entry.main by webpack.config.d/pdfjs-entry.js.
//
// Background: Same pattern as yjs-bootstrap.js — Kotlin/WasmJS compiles to ES modules
// where `let require` is undefined, so we bundle pdfjs-dist via this CJS entry and
// expose it on globalThis for js() shims.

const pdfjsLib = require('pdfjs-dist');
globalThis.pdfjsLib = pdfjsLib;
// Disable internal worker loading — we run pdf.js on main thread.
// Without this, pdf.js tries to guess the worker URL and hits 404.
globalThis.pdfjsLib.GlobalWorkerOptions.workerSrc = 'pdf.worker.min.js';
