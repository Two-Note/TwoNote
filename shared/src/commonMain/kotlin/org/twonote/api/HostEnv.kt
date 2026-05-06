package org.twonote.api

import okio.Path
import okio.FileSystem

/**
 * Defines the standard file system sandbox for the application and its plugins.
 *
 * Because TwoNote is a multiplatform application, file system paths differ drastically
 * between Android, iOS, and Desktop. The [HostEnvironment] abstracts these differences,
 * providing a standardized directory structure.
 *
 * Plugins should **never** hardcode file paths. Instead, they should resolve their
 * paths relative to these provided directories to ensure cross-platform compatibility.
 */
interface HostEnvironment {

    /**
     * The absolute base directory for the entire TwoNote application sandbox.
     * All other standard directories are nested within this root.
     */
    val rootDir: Path

    /**
     * The directory for temporary, ephemeral files.
     */
    val cacheDir: Path get() = rootDir / "cache"

    /**
     * The directory for configuration files and user preferences.
     */
    val settingsDir: Path get() = rootDir / "settings"

    /**
     * The directory for heavy, persistent application data.
     */
    val dataDir: Path get() = rootDir / "data"

    /**
     * Idempotent utility to construct the base directory structure.
     *
     * The host application's kernel should call this exactly once during the early
     * boot phase, *before* any plugins are loaded, to guarantee the sandbox exists.
     *
     * @param fs The file system implementation to use (defaults to [DefaultFileSystem]).
     */
    fun ensureDirectoriesExist(fs: FileSystem = DefaultFileSystem) {
        fs.createDirectories(rootDir)
        fs.createDirectories(cacheDir)
        fs.createDirectories(settingsDir)
        fs.createDirectories(dataDir)
    }
}

/**
 * The platform-specific singleton instance of the [HostEnvironment].
 *
 * Each target platform (e.g., `androidMain`, `iosMain`, `jvmMain`) must provide an
 * `actual` implementation of this variable, mapping [HostEnvironment.rootDir] to
 * the appropriate OS-level application folder (like `Context.filesDir` on Android).
 */
expect val HostEnv: HostEnvironment

/**
 * The platform-specific default file system implementation.
 *
 * Each target platform must provide an `actual` implementation. Typically, this
 * will map directly to `FileSystem.SYSTEM` in the platform modules, but it is
 * abstracted here to allow for easily injecting mock file systems during testing.
 */
expect val DefaultFileSystem: FileSystem
