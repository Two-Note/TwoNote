package org.twonote.shared

import okio.Path
import okio.FileSystem

interface HostEnvironment {
    val rootDir: Path
    val cacheDir: Path get() = rootDir / "cache"
    val settingsDir: Path get() = rootDir / "settings"
    val dataDir: Path get() = rootDir / "data"

    /**
     * Call this during app startup to ensure the folder structure
     * exists before any plugins try to use it.
     */
    fun ensureDirectoriesExist(fs: FileSystem = DefaultFileSystem) {
        fs.createDirectories(rootDir)
        fs.createDirectories(cacheDir)
        fs.createDirectories(settingsDir)
        fs.createDirectories(dataDir)
    }
}

expect val HostEnv: HostEnvironment
expect val DefaultFileSystem: FileSystem
