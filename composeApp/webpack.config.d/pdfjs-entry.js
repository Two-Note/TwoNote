// Prepends pdfjs-bootstrap.js to the webpack entry so globalThis.pdfjsLib is set
// before the Kotlin/WasmJS module initialises.
//
// __dirname = build/wasm/packages/twonote-composeApp/ (generated config dir).
// ../../../../ = project root.
// ../../ = build/wasm/ (yarn workspace root with node_modules).

if (!config.entry) config.entry = {};
if (!config.entry.main) config.entry.main = [];

var pdfjsBootstrapPath = require('path').resolve(__dirname, '../../../../composeApp/pdfjs-bootstrap.js');
if (Array.isArray(config.entry.main)) {
    config.entry.main.unshift(pdfjsBootstrapPath);
} else {
    config.entry.main = [pdfjsBootstrapPath, config.entry.main];
}

config.resolve = config.resolve || {};
config.resolve.modules = config.resolve.modules || ['node_modules'];
var pdfjsWasmModules = require('path').resolve(__dirname, '../../node_modules');
if (!config.resolve.modules.includes(pdfjsWasmModules)) {
    config.resolve.modules.push(pdfjsWasmModules);
}

console.log('[TwoNote] PDF.js bootstrap prepended to webpack entry:', pdfjsBootstrapPath);
