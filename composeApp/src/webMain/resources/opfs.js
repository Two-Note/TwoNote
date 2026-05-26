/**
 * OPFS Bridge - Provides storage utilities for TwoNote
 * Implements persistent storage using OPFS with localStorage fallback
 */

let opfsRoot = null;
let useOpfs = true;

/**
 * Initialize OPFS or fallback to localStorage
 */
function initializeOpfs() {
    if (typeof navigator !== 'undefined' && 'storage' in navigator && 'getDirectory' in navigator.storage) {
        navigator.storage.getDirectory().then(dir => {
            opfsRoot = dir;
            useOpfs = true;
            console.log('[OPFS] Using OPFS for file storage');
        }).catch(e => {
            console.warn('[OPFS] Failed to initialize OPFS:', e);
            useOpfs = false;
        });
    } else {
        useOpfs = false;
        console.log('[OPFS] OPFS not available, using localStorage');
    }
}

/**
 * Read a file from storage
 */
function readFromStorage(path) {
    try {
        // Check session cache first
        const cacheKey = `__opfs_cache_${path}`;
        const cached = sessionStorage.getItem(cacheKey);
        if (cached !== null) {
            return cached;
        }

        // Try localStorage
        const stored = localStorage.getItem(path);
        if (stored !== null) {
            sessionStorage.setItem(cacheKey, stored);
            return stored;
        }

        throw new Error(`File not found: ${path}`);
    } catch (e) {
        console.error('[OPFS] Read error:', e);
        throw e;
    }
}

/**
 * Write a file to storage
 */
function writeToStorage(path, content) {
    try {
        // Write to localStorage immediately for sync access
        localStorage.setItem(path, content);

        // Update cache
        const cacheKey = `__opfs_cache_${path}`;
        sessionStorage.setItem(cacheKey, content);

        // Also write to OPFS asynchronously
        if (useOpfs && opfsRoot) {
            writeToOpfsAsync(path, content).catch(e => {
                console.warn('[OPFS] Failed to write to OPFS:', e);
            });
        }
    } catch (e) {
        console.error('[OPFS] Write error:', e);
        throw e;
    }
}

/**
 * Async write to OPFS (background operation)
 */
async function writeToOpfsAsync(path, content) {
    if (!opfsRoot) return;

    try {
        const pathParts = path.split('/').filter(p => p);
        let current = opfsRoot;

        // Create/navigate directories
        for (let i = 0; i < pathParts.length - 1; i++) {
            current = await current.getDirectoryHandle(pathParts[i], { create: true });
        }

        // Create/write file
        const fileName = pathParts[pathParts.length - 1];
        if (fileName) {
            const fileHandle = await current.getFileHandle(fileName, { create: true });
            const writable = await fileHandle.createWritable();
            await writable.write(new Blob([content]));
            await writable.close();
        }
    } catch (e) {
        console.warn('[OPFS] Failed to write to OPFS async:', e);
    }
}

// Initialize on script load
initializeOpfs();

// Export for use in Kotlin/JS
if (typeof window !== 'undefined') {
    window.initializeOpfs = initializeOpfs;
    window.readFromStorage = readFromStorage;
    window.writeToStorage = writeToStorage;
}

