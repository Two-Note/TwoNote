package org.twonote.api
import okio.FileSystem
import okio.Path
expect suspend fun FileSystem.readAsync(path: Path): ByteArray
expect suspend fun FileSystem.writeAsync(path: Path, data: ByteArray)
expect suspend fun FileSystem.existsAsync(path: Path): Boolean
expect suspend fun FileSystem.deleteAsync(path: Path)
expect suspend fun FileSystem.listAsync(path: Path): List<Path>
expect suspend fun FileSystem.createDirectoryAsync(path: Path): Unit
expect suspend fun FileSystem.listRecursiveAsync(path: Path): List<Path>
