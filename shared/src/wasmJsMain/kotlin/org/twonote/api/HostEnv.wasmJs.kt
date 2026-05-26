package org.twonote.api

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

actual object FileSystemProvider {
    actual val hostEnv: HostEnvironment = object : HostEnvironment {
        override val rootDir: Path = "/twonote".toPath()

        /**
         * No-op for the OPFS bridge. The worker handles implicit directory creation
         * on write, so synchronous directory creation is neither necessary nor possible.
         */
        override fun ensureDirectoriesExist(fs: FileSystem?) {
        }
    }

    /**
     * WASM uses OPFS backend
     */
    actual val fileSystem: FileSystem = OpfsFileSystem()
}
