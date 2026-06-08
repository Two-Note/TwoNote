@file:OptIn(ExperimentalWasmJsInterop::class)

package org.twonote.api

import kotlinx.coroutines.delay
import okio.FileHandle
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.Source
import kotlin.js.JsAny
import kotlin.js.JsString

private fun initWorker(): Unit = js("""(function() {
    if (!window._twonoteFileWorker) {
        window._twonoteFileWorker = new Worker('file_worker.js');
        window._twonoteWorkerMsgId = 0;
        window._twonoteResponseStore = {};
        window._twonoteWorkerReady = false;
        window._twonoteWorkerInitError = null;
        
        const initId = ++window._twonoteWorkerMsgId;
        
        window._twonoteFileWorker.addEventListener('message', (e) => {
            // Handle the INIT response exclusively
            if (e.data.id === initId) {
                if (e.data.error) {
                    window._twonoteWorkerInitError = e.data.error.toString();
                } else if (e.data.success === false) {
                    window._twonoteWorkerInitError = "OPFS initialization failed in worker (navigator.storage not available).";
                } else {
                    window._twonoteWorkerReady = true;
                }
            } else {
                // Store standard responses for consumption
                window._twonoteResponseStore[e.data.id] = e.data;
            }
        });
        
        window._twonoteFileWorker.postMessage({ id: initId, type: 'INIT' });
    }
})()""")

private fun isWorkerReady(): Boolean = js("window._twonoteWorkerReady === true")

private fun getWorkerInitError(): JsAny? = js("window._twonoteWorkerInitError ? window._twonoteWorkerInitError : null")

private fun postWorkerMessage(type: String, path: String): Int = js("""(function(t, p) {
    const id = ++window._twonoteWorkerMsgId;
    window._twonoteFileWorker.postMessage({ id: id, type: t, path: p });
    return id;
})(type, path)""")

private fun postWorkerMessageWithBinaryData(type: String, path: String, latin1: String): Int = js("""(function(t, p, s) {
    const id = ++window._twonoteWorkerMsgId;
    const len = s.length;
    const u8 = new Uint8Array(len);
    for (let i = 0; i < len; i++) u8[i] = s.charCodeAt(i);
    window._twonoteFileWorker.postMessage({ id: id, type: t, path: p, data: u8 });
    return id;
})(type, path, latin1)""")

private fun consumeResponse(id: Int): JsAny? = js("""(function(msgId) {
    const resp = window._twonoteResponseStore[msgId];
    if (resp) delete window._twonoteResponseStore[msgId];
    return resp || null;
})(id)""")

private fun getResponseError(obj: JsAny): JsAny? = js("(obj && obj.error) ? obj.error : null")

private fun readResponseAsLatin1(obj: JsAny): String = js("""(function(o) {
    const data = o.data;
    const len = data.length;
    let result = '';
    const chunkSize = 8192;
    for (let i = 0; i < len; i += chunkSize) {
        const end = Math.min(i + chunkSize, len);
        const chunk = data.subarray(i, end);
        result += String.fromCharCode.apply(null, chunk);
    }
    return result;
})(obj)""")

private fun getResponseExists(obj: JsAny): Boolean = js("obj.exists === true")

private fun getResponseListLength(obj: JsAny): Int = js("((o) => (o && o.list) ? o.list.length : 0)(obj)")

private fun getResponseListElement(obj: JsAny, index: Int): JsString = js("((o, i) => o.list[i])(obj, index)")

class OpfsFileSystem : FileSystem() {
    init {
        initWorker()
    }

    private suspend fun awaitInit() {
        while (true) {
            if (isWorkerReady()) return
            val err = getWorkerInitError()
            if (err != null) throw Exception("Worker initialization failed: " + err.toString())
            delay(10)
        }
    }

    private suspend fun awaitResponse(id: Int): JsAny {
        while (true) {
            val response = consumeResponse(id)
            if (response != null) return response
            delay(10)
        }
    }

    private suspend fun checkError(id: Int) {
        val response = awaitResponse(id)
        val error = getResponseError(response)
        if (error != null) throw Exception(error.toString())
    }

    suspend fun readAsync(path: Path): ByteArray {
        awaitInit()
        val id = postWorkerMessage("READ", path.toString())
        val response = awaitResponse(id)
        val error = getResponseError(response)
        if (error != null) throw Exception(error.toString())
        val str = readResponseAsLatin1(response)
        val result = ByteArray(str.length)
        for (i in str.indices) {
            result[i] = str[i].code.toByte()
        }
        return result
    }

    suspend fun writeAsync(path: Path, data: ByteArray) {
        awaitInit()
        val latin1 = buildString(data.size) {
            for (b in data) {
                append((b.toInt() and 0xFF).toChar())
            }
        }
        val id = postWorkerMessageWithBinaryData("WRITE", path.toString(), latin1)
        checkError(id)
    }

    suspend fun createDirectoryAsync(path: Path) {
        awaitInit()
        val id = postWorkerMessage("MKDIR", path.toString())
        checkError(id)
    }

    suspend fun existsAsync(path: Path): Boolean {
        awaitInit()
        val id = postWorkerMessage("EXISTS", path.toString())
        val response = awaitResponse(id)
        val error = getResponseError(response)
        if (error != null) throw Exception(error.toString())
        return getResponseExists(response)
    }

    suspend fun deleteAsync(path: Path) {
        awaitInit()
        val id = postWorkerMessage("DELETE", path.toString())
        checkError(id)
    }

    suspend fun listRecursiveAsync(path: Path): List<Path> {
        awaitInit()
        val id = postWorkerMessage("LIST_RECURSIVE", path.toString())
        val response = awaitResponse(id)
        val error = getResponseError(response)
        if (error != null) throw Exception(error.toString())

        val length = getResponseListLength(response)
        val result = mutableListOf<Path>()
        for (i in 0 until length) {
            result.add(getResponseListElement(response, i).toString().toPath())
        }
        return result
    }

    suspend fun listAsync(dir: Path): List<Path> {
        awaitInit()
        val id = postWorkerMessage("LIST", dir.toString())
        val response = awaitResponse(id)
        val error = getResponseError(response)
        if (error != null) throw Exception(error.toString())

        val length = getResponseListLength(response)
        val result = mutableListOf<Path>()
        for (i in 0 until length) {
            val childName = getResponseListElement(response, i).toString()
            result.add(dir / childName)
        }
        return result
    }

    override fun canonicalize(path: Path): Path = path
    override fun source(file: Path): Source =
        throw UnsupportedOperationException("OPFS Worker requires async execution. Use readAsync() from a coroutine instead.")
    override fun sink(file: Path, mustCreate: Boolean): Sink =
        throw UnsupportedOperationException("OPFS Worker requires async execution. Use writeAsync() from a coroutine instead.")
    override fun appendingSink(file: Path, mustExist: Boolean): Sink =
        throw UnsupportedOperationException("Not supported")
    override fun atomicMove(source: Path, target: Path) = throw UnsupportedOperationException("Not supported")
    override fun copy(source: Path, target: Path) = throw UnsupportedOperationException("Not supported")
    override fun createDirectory(dir: Path, mustCreate: Boolean) {}
    override fun createSymlink(source: Path, target: Path) = throw UnsupportedOperationException("Not supported")
    override fun delete(path: Path, mustExist: Boolean) = throw UnsupportedOperationException("Use deleteAsync")
    override fun deleteRecursively(fileOrDirectory: Path, mustExist: Boolean) = throw UnsupportedOperationException("Use deleteAsync")
    override fun list(dir: Path): List<Path> = throw UnsupportedOperationException("Not supported")
    override fun listOrNull(dir: Path): List<Path>? = null
    override fun metadataOrNull(path: Path) = null
    override fun openReadOnly(file: Path): FileHandle = throw UnsupportedOperationException("Not supported")
    override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle = throw UnsupportedOperationException("Not supported")
}