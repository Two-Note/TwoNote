package org.twonote.api

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

actual object FileSystemProvider {
    actual val hostEnv: HostEnvironment = object : HostEnvironment {
        override val rootDir: Path = "/twonote".toPath()

        /**
         * No-op for the OPFS bridge since directories cannot be created synchronously
         * via the worker; the worker handles implicit directory creation on write.
         */
        override fun ensureDirectoriesExist(fs: FileSystem?) {
        }
    }

    actual val fileSystem: FileSystem = OpfsFileSystem()
}
