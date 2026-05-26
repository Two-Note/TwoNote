package org.twonote.api
import kotlinx.coroutines.delay
import okio.Buffer
import okio.FileHandle
import okio.FileSystem
import okio.Path
import okio.Sink
import okio.Source

@JsFun("""
() => {
    if (!window._twonoteFileWorker) {
        window._twonoteFileWorker = new Worker('file_worker.js');
        window._twonoteWorkerMsgId = 0;
        window._twonoteResponseStore = {};
        window._twonoteFileWorker.addEventListener('message', (e) => {
            window._twonoteResponseStore[e.data.id] = e.data;
        });
        window._twonoteFileWorker.postMessage({ id: ++window._twonoteWorkerMsgId, type: 'INIT' });
    }
}
""")
private external fun initWorker()

@JsFun("""
(type, path, dataStr) => {
    const id = ++window._twonoteWorkerMsgId;
    let data = undefined;
    if (dataStr != null) data = new TextEncoder().encode(dataStr);
    window._twonoteFileWorker.postMessage({ id, type, path, data });
    return id;
}
""")
private external fun postWorkerMessage(type: String, path: String, dataStr: String?): Int

@JsFun("""
(id) => {
    const resp = window._twonoteResponseStore[id];
    if (resp) delete window._twonoteResponseStore[id];
    return resp || null;
}
""")
private external fun consumeResponse(id: Int): JsAny?

@JsFun("(obj) => (obj && obj.error) ? obj.error.toString() : null")
private external fun getResponseError(obj: JsAny): String?

@JsFun("(obj) => new TextDecoder().decode(obj.data)")
private external fun decodeResponseData(obj: JsAny): String

@JsFun("(obj) => obj.exists")
private external fun getResponseExists(obj: JsAny): Boolean

class OpfsFileSystem : FileSystem() {
    init {
        initWorker()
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
        if (error != null) throw Exception(error)
    }

    suspend fun readAsync(path: Path): ByteArray {
        val id = postWorkerMessage("READ", path.toString(), null)
        val response = awaitResponse(id)
        val error = getResponseError(response)
        if (error != null) throw Exception(error)
        val text = decodeResponseData(response)
        return text.encodeToByteArray()
    }

    suspend fun writeAsync(path: Path, data: ByteArray) {
        val dataStr = data.decodeToString()
        val id = postWorkerMessage("WRITE", path.toString(), dataStr)
        checkError(id)
    }

    suspend fun existsAsync(path: Path): Boolean {
        val id = postWorkerMessage("EXISTS", path.toString(), null)
        val response = awaitResponse(id)
        val error = getResponseError(response)
        if (error != null) throw Exception(error)
        return getResponseExists(response)
    }

    suspend fun deleteAsync(path: Path) {
        val id = postWorkerMessage("DELETE", path.toString(), null)
        checkError(id)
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
