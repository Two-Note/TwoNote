// Webpack 5+ requires explicit configuration for Node.js modules
// Configure fallbacks for okio's node module dependencies

config.resolveLoader = config.resolveLoader || {};
config.resolve = config.resolve || {};
config.resolve.fallback = config.resolve.fallback || {};

config.resolve.fallback["fs"] = false;
config.resolve.fallback["crypto"] = false;
config.resolve.fallback["stream"] = false;
config.resolve.fallback["util"] = false;
config.resolve.fallback["buffer"] = false;
config.resolve.fallback["os"] = false;
config.resolve.fallback["path"] = false;

console.log("[TwoNote] Webpack fallbacks configured to disable Node.js modules");

