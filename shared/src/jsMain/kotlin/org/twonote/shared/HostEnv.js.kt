package org.twonote.shared

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

actual val HostEnv: HostEnvironment = object : HostEnvironment {
    override val rootDir: Path = "/twonote".toPath()

    override fun ensureDirectoriesExist(fs: FileSystem) {

    }
}

actual val DefaultFileSystem: FileSystem = FakeFileSystem()
