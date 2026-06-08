package org.twonote.api
import kotlinx.browser.window
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.Buffer
import okio.FileHandle
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.Source
import okio.Timeout
import org.w3c.dom.Worker
import org.w3c.files.Blob
import org.w3c.files.FileReader
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.Int8Array
class OpfsFileSystem : FileSystem() {
    private val worker = Worker("file_worker.js")
    private var messageIdCounter = 0

    private val initDeferred = CompletableDeferred<Unit>()

    init {
        val initId = ++messageIdCounter
        val msg = js("{}")
        msg.id = initId
        msg.type = "INIT"

        var actualListener: ((dynamic) -> Unit)? = null
        actualListener = { e: dynamic ->
            if (e.data.id == initId) {
                worker.removeEventListener("message", actualListener)
                if (e.data.error != null) {
                    initDeferred.completeExceptionally(Exception(e.data.error as String))
                } else {
                    initDeferred.complete(Unit)
                }
            }
        }

        worker.addEventListener("message", actualListener)
        worker.postMessage(msg)
    }

    private suspend fun sendMessageAndAwaitResponse(messageType: String, messagePath: String = "", messageData: dynamic = null): dynamic {
        initDeferred.await()
        return suspendCancellableCoroutine { continuation ->
            val id = ++messageIdCounter
            val msg = js("{}")
            msg.id = id
            msg.type = messageType
            if (messagePath.isNotEmpty()) msg.path = messagePath
            if (messageData != null) msg.data = messageData
            val listener: (dynamic) -> Unit = { e: dynamic ->
                val data = e.data
                if (data.id == id) {
                    if (data.error != null) {
                        continuation.resumeWithException(Exception(data.error as String))
                    } else {
                        continuation.resume(data)
                    }
                }
            }
            var actualListener: ((dynamic) -> Unit)? = null
            actualListener = { e: dynamic ->
                if (e.data.id == id) {
                    worker.removeEventListener("message", actualListener)
                    listener(e)
                }
            }
            worker.addEventListener("message", actualListener)
            worker.postMessage(msg)
        }
    }

    suspend fun readAsync(path: Path): ByteArray {
        val response = sendMessageAndAwaitResponse("READ", path.toString())
        val u8array = response.data.unsafeCast<Uint8Array>()
        return Int8Array(u8array.buffer, u8array.byteOffset, u8array.length).unsafeCast<ByteArray>()
    }
    suspend fun writeAsync(path: Path, data: ByteArray) {
        val u8array = Uint8Array(data.toTypedArray())
        sendMessageAndAwaitResponse("WRITE", path.toString(), u8array)
    }

    suspend fun createDirectoryAsync(path: Path) {
        sendMessageAndAwaitResponse("MKDIR", path.toString())
    }
    suspend fun existsAsync(path: Path): Boolean {
        val response = sendMessageAndAwaitResponse("EXISTS", path.toString())
        return response.exists as Boolean
    }
    suspend fun deleteAsync(path: Path) {
        sendMessageAndAwaitResponse("DELETE", path.toString())
    }
    suspend fun listRecursiveAsync(path: Path): List<Path> {
        val response = sendMessageAndAwaitResponse("LIST_RECURSIVE", path.toString())
        val filesArray = response.list.unsafeCast<Array<String>>()
        return filesArray.map { it.toPath() }
    }

    suspend fun listAsync(dir: Path): List<Path> {
        val response = sendMessageAndAwaitResponse("LIST", dir.toString())

        val filesArray = response.list.unsafeCast<Array<String>>()

        return filesArray.map { it.toPath() }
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
    /**
     * Directory creation is a no-op in the OPFS bridge because it requires async worker
     * communication. The worker handles implicit directory creation on write.
     */
    override fun createDirectory(dir: Path, mustCreate: Boolean) {
    }
    override fun createSymlink(source: Path, target: Path) = throw UnsupportedOperationException("Not supported")
    override fun delete(path: Path, mustExist: Boolean) = throw UnsupportedOperationException("Use deleteAsync")
    override fun deleteRecursively(fileOrDirectory: Path, mustExist: Boolean) = throw UnsupportedOperationException("Use deleteAsync")
    override fun list(dir: Path): List<Path> = throw UnsupportedOperationException("Not supported")
    override fun listOrNull(dir: Path): List<Path>? = null
    override fun metadataOrNull(path: Path) = null
    override fun openReadOnly(file: Path): FileHandle = throw UnsupportedOperationException("Not supported")
    override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle = throw UnsupportedOperationException("Not supported")
}
