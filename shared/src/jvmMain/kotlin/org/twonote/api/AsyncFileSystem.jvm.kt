package org.twonote.api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
actual suspend fun FileSystem.readAsync(path: Path): ByteArray {
    return withContext(Dispatchers.IO) {
        read(path) { readByteArray() }
    }
}
actual suspend fun FileSystem.writeAsync(path: Path, data: ByteArray) {
    withContext(Dispatchers.IO) {
        write(path) { write(data) }
    }
}
actual suspend fun FileSystem.existsAsync(path: Path): Boolean {
    return withContext(Dispatchers.IO) {
        exists(path)
    }
}
actual suspend fun FileSystem.deleteAsync(path: Path) {
    withContext(Dispatchers.IO) {
        delete(path)
    }
}
actual suspend fun FileSystem.listAsync(path: Path): List<Path> {
    return withContext(Dispatchers.IO) {
        list(path)
    }
}
