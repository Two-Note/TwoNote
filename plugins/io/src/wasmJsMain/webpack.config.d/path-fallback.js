// okio tries to import Node.js 'path' module which isn't available in browser
// This fallback tells webpack to use an empty module instead of failing
config.resolve = config.resolve || {};
config.resolve.fallback = config.resolve.fallback || {};
config.resolve.fallback['path'] = false;
