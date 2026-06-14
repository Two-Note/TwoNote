// Prepends yjs-bootstrap.js to the webpack entry so globalThis.Yjs is set
// before the Kotlin/WasmJS module initialises.
//
// __dirname here = build/wasm/packages/twonote-composeApp/ (generated config dir).
// ../../../../ navigates back to the project root.
// ../../ navigates to build/wasm/ (yarn workspace root with node_modules).

const path = require('path');
const bootstrapPath = path.resolve(
    __dirname,
    '../../../../composeApp/yjs-bootstrap.js'
);

if (!config.entry) {
    config.entry = {};
}
if (!config.entry.main) {
    config.entry.main = [];
}
if (Array.isArray(config.entry.main)) {
    config.entry.main.unshift(bootstrapPath);
} else {
    config.entry.main = [bootstrapPath, config.entry.main];
}

// yjs-bootstrap.js lives outside build/wasm/, so webpack's default node_modules
// traversal doesn't reach build/wasm/node_modules/ where yarn installed yjs.
// Add it explicitly so require('yjs') resolves correctly.
config.resolve = config.resolve || {};
config.resolve.modules = config.resolve.modules || ['node_modules'];
const wasmNodeModules = path.resolve(__dirname, '../../node_modules');
if (!config.resolve.modules.includes(wasmNodeModules)) {
    config.resolve.modules.push(wasmNodeModules);
}

console.log('[TwoNote] Yjs bootstrap prepended to webpack entry:', bootstrapPath);
console.log('[TwoNote] Wasm node_modules added to resolve.modules:', wasmNodeModules);
