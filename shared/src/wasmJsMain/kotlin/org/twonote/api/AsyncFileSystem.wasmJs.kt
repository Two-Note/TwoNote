package org.twonote.api
import okio.FileSystem
import okio.Path
actual suspend fun FileSystem.readAsync(path: Path): ByteArray {
    return if (this is OpfsFileSystem) {
        this.readAsync(path)
    } else {
        read(path) { readByteArray() }
    }
}
actual suspend fun FileSystem.writeAsync(path: Path, data: ByteArray) {
    if (this is OpfsFileSystem) {
        this.writeAsync(path, data)
    } else {
        write(path) { write(data) }
    }
}
actual suspend fun FileSystem.existsAsync(path: Path): Boolean {
    return if (this is OpfsFileSystem) {
        this.existsAsync(path)
    } else {
        try {
            exists(path)
        } catch(e: Exception) {
            false
        }
    }
}
actual suspend fun FileSystem.deleteAsync(path: Path) {
    if (this is OpfsFileSystem) {
        this.deleteAsync(path)
    } else {
        delete(path)
    }
}
actual suspend fun FileSystem.listAsync(path: Path): List<Path> {
     if (this is OpfsFileSystem) {
        return this.listAsync(path)
    } else {
        return list(path)
    }
}

actual suspend fun FileSystem.createDirectoryAsync(path: Path): Unit {
    if (this is OpfsFileSystem) {
        return this.createDirectoryAsync(path)
    } else {
        return createDirectory(path)
    }
}
actual suspend fun FileSystem.listRecursiveAsync(path: Path): List<Path> {
    return if (this is OpfsFileSystem) {
        this.listRecursiveAsync(path)
    } else {
        listRecursively(path).toList()
    }
}
