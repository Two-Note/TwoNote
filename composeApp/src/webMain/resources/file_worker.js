/**
 * TwoNote File Worker
 * Handles all OPFS I/O operations in a background thread.
 *
 * Uses the standard async FileSystem Access API (getFile / createWritable) instead of
 * FileSystemSyncAccessHandle so that cross-origin isolation headers (COOP/COEP) are
 * NOT required.  This makes the storage layer work in all modern browsers regardless
 * of how the server is configured.
 *
 * Initialisation is serialised: every message waits for the single initPromise to settle
 * before processing, so there is no race between worker startup and the first I/O call.
 */

let root = null;

/**
 * A single shared promise that resolves once the OPFS root handle is acquired.
 * All message handlers await this before touching `root`, which eliminates the
 * race condition between worker startup and the first READ/WRITE request.
 */
const initPromise = (async () => {
    try {
        if (typeof navigator !== 'undefined' && navigator.storage && navigator.storage.getDirectory) {
            root = await navigator.storage.getDirectory();
            console.log('[FileWorker] OPFS initialized');
        } else {
            console.warn('[FileWorker] OPFS not available in this context');
        }
    } catch (e) {
        console.warn('[FileWorker] OPFS initialization failed:', e);
    }
})();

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
 * Handle messages from the main thread.
 * Every branch awaits initPromise first so that `root` is always set before use.
 */
self.onmessage = async (event) => {
    const { id, type, path, data } = event.data;

    try {
        // Always wait for OPFS to finish initialising before processing any request.
        await initPromise;

        switch (type) {
            case 'INIT':
                self.postMessage({ id, success: root !== null });
                break;

            case 'READ': {
                if (!root) throw new Error('OPFS not available');
                const readContent = await readFile(path);
                self.postMessage({ id, data: readContent }, [readContent.buffer]);
                break;
            }

            case 'WRITE': {
                if (!root) throw new Error('OPFS not available');
                await writeFile(path, data);
                self.postMessage({ id, success: true });
                break;
            }

            case 'DELETE': {
                if (!root) throw new Error('OPFS not available');
                await deleteFile(path);
                self.postMessage({ id, success: true });
                break;
            }

            case 'MKDIR': {
                if (!root) throw new Error('OPFS not available');
                await createDirectory(path);
                self.postMessage({ id, success: true });
                break;
            }

            case 'EXISTS': {
                if (!root) throw new Error('OPFS not available');
                const exists = await fileExists(path);
                self.postMessage({ id, exists });
                break;
            }

            case 'LIST': {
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
            }

            case 'LIST_RECURSIVE': {
                if (!root) throw new Error('OPFS not initialized');
                const recursiveList = await listRecursive(path);
                self.postMessage({ id, list: recursiveList });
                break;
            }

            default:
                throw new Error(`Unknown message type: ${type}`);
        }
    } catch (error) {
        self.postMessage({ id, error: error.message });
    }
};

/**
 * Read file from OPFS using the standard async File API.
 * Does not require cross-origin isolation.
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
        const file = await fileHandle.getFile();
        const buffer = await file.arrayBuffer();
        return new Uint8Array(buffer);
    } catch (e) {
        if (e.name === 'NotFoundError') {
            throw new Error(`File not found: ${path}`);
        }
        throw e;
    }
}

/**
 * Write file to OPFS using FileSystemWritableFileStream.
 * Does not require cross-origin isolation.
 */
async function writeFile(path, data) {
    const pathParts = path.split('/').filter(p => p);
    const fileName = pathParts.pop();

    const dirHandle = await ensurePath(root, pathParts);
    const fileHandle = await dirHandle.getFileHandle(fileName, { create: true });

    const writable = await fileHandle.createWritable();
    try {
        const uint8Data = data instanceof Uint8Array ? data : new Uint8Array(data);
        await writable.write(uint8Data);
    } finally {
        await writable.close();
    }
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
 * Recursively list all files under a directory (depth-first, files only, no directories).
 * Returns full absolute paths like "/dir/sub/file.txt".
 */
async function listRecursive(path) {
    const pathParts = path.split('/').filter(p => p);
    let currentDir = root;
    for (const part of pathParts) {
        currentDir = await currentDir.getDirectoryHandle(part);
    }

    const result = [];

    async function traverse(dirHandle, dirPath) {
        for await (const [name, handle] of dirHandle.entries()) {
            const fullEntryPath = dirPath + '/' + name;
            if (handle.kind === 'directory') {
                await traverse(handle, fullEntryPath);
            } else {
                result.push(fullEntryPath);
            }
        }
    }

    await traverse(currentDir, path);
    return result;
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
