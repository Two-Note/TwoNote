/**
 * TwoNote File Worker
 * Handles all OPFS I/O operations in a background thread
 * Uses the Synchronous FileSystemSyncAccessHandle API for performance
 */

let root = null;

// Initialize OPFS root on worker startup
async function initOpfs() {
    try {
        if (typeof navigator !== 'undefined' && navigator.storage && navigator.storage.getDirectory) {
            root = await navigator.storage.getDirectory();
            console.log('[FileWorker] OPFS initialized');
            return true;
        }
    } catch (e) {
        console.warn('[FileWorker] OPFS initialization failed:', e);
    }
    return false;
}

/**
 * Ensure directory exists by creating all parent directories
 */
async function ensurePath(dirHandle, pathParts) {
    let current = dirHandle;
    for (const part of pathParts) {
        if (part) {
            current = await current.getDirectoryHandle(part, { create: true });
        }
    }
    return current;
}

/**
 * Handle messages from the main thread
 */
self.onmessage = async (event) => {
    const { id, type, path, data } = event.data;

    try {
        switch (type) {
            case 'INIT':
                const initialized = await initOpfs();
                self.postMessage({ id, success: initialized });
                break;

            case 'READ':
                if (!root) {
                    throw new Error('OPFS not initialized');
                }
                const readContent = await readFile(path);
                self.postMessage({ id, data: readContent }, [readContent.buffer]);
                break;

            case 'WRITE':
                if (!root) {
                    throw new Error('OPFS not initialized');
                }
                await writeFile(path, data);
                self.postMessage({ id, success: true });
                break;

            case 'DELETE':
                if (!root) {
                    throw new Error('OPFS not initialized');
                }
                await deleteFile(path);
                self.postMessage({ id, success: true });
                break;

            case 'MKDIR':
                if (!root) {
                    throw new Error('OPFS not initialized');
                }
                await createDirectory(path);
                self.postMessage({ id, success: true });
                break;

            case 'EXISTS':
                if (!root) {
                    throw new Error('OPFS not initialized');
                }
                const exists = await fileExists(path);
                self.postMessage({ id, exists });
                break;

            case 'LIST':
                if (!root) {
                    throw new Error('OPFS not initialized');
                }
                const pathParts = path.split('/').filter(p => p);
                let currentDir = root;
                for (const part of pathParts) {
                    currentDir = await currentDir.getDirectoryHandle(part);
                }

                const list = [];
                for await (const [name, handle] of currentDir.entries()) {
                    list.push(name);
                }
                self.postMessage({ id, list });
                break;

            default:
                throw new Error(`Unknown message type: ${type}`);
        }
    } catch (error) {
        self.postMessage({ id, error: error.message });
    }
};

/**
 * Read file from OPFS
 */
async function readFile(path) {
    const pathParts = path.split('/').filter(p => p);
    const fileName = pathParts.pop();

    try {
        let current = root;
        for (const part of pathParts) {
            current = await current.getDirectoryHandle(part);
        }

        const fileHandle = await current.getFileHandle(fileName);
        const accessHandle = await fileHandle.createSyncAccessHandle();
        const size = accessHandle.getSize();
        const buffer = new Uint8Array(size);
        accessHandle.read(buffer, { at: 0 });
        accessHandle.close();
        return buffer;
    } catch (e) {
        if (e.name === 'NotFoundError') {
            throw new Error(`File not found: ${path}`);
        }
        throw e;
    }
}

/**
 * Write file to OPFS
 */
async function writeFile(path, data) {
    const pathParts = path.split('/').filter(p => p);
    const fileName = pathParts.pop();

    let current = await ensurePath(root, pathParts);

    const fileHandle = await current.getFileHandle(fileName, { create: true });
    const accessHandle = await fileHandle.createSyncAccessHandle();
    accessHandle.truncate(0);
    const uint8Data = data instanceof Uint8Array ? data : new Uint8Array(data);
    accessHandle.write(uint8Data, { at: 0 });
    accessHandle.flush();
    accessHandle.close();
}

/**
 * Delete file from OPFS
 */
async function deleteFile(path) {
    const pathParts = path.split('/').filter(p => p);
    const fileName = pathParts.pop();

    try {
        let current = root;
        for (const part of pathParts) {
            current = await current.getDirectoryHandle(part);
        }
        await current.removeEntry(fileName);
    } catch (e) {
        if (e.name !== 'NotFoundError') {
            throw e;
        }
        // Silently ignore not found
    }
}

/**
 * Create directory in OPFS
 */
async function createDirectory(path) {
    const pathParts = path.split('/').filter(p => p);
    await ensurePath(root, pathParts);
}

/**
 * Check if file exists
 */
async function fileExists(path) {
    try {
        await readFile(path);
        return true;
    } catch (e) {
        return false;
    }
}

// Initialize on startup
initOpfs();
