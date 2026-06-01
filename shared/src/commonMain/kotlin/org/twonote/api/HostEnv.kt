package org.twonote.api

import okio.Path
import okio.FileSystem

/**
 * Defines the standard file system for the application and its plugins.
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
     * The absolute base directory for the entire TwoNote application.
     */
    val rootDir: Path

    /**
     * The directory for the default / fallback workspace
     */
    val defaultWorkspaceDir: Path get() = rootDir / "workspace"

    /**
     * The directory for the global, workspace independent files
     */
    val globalDir: Path get() = rootDir / "global"

    /**
     * Idempotent utility to construct the base directory structure.
     *
     * The host application's kernel should call this exactly once during the early
     * boot phase, *before* any plugins are loaded, to guarantee the sandbox exists.
     *
     * @param fs The file system implementation to use (defaults to [FileSystemProvider.fileSystem]).
     */
    fun ensureDirectoriesExist(fs: FileSystem? = null) {
        val fileSystem = fs ?: FileSystemProvider.fileSystem
        fileSystem.createDirectories(rootDir)
        fileSystem.createDirectories(defaultWorkspaceDir)
        fileSystem.createDirectories(globalDir)
    }
}

/**
 * Provides platform-specific file system implementations.
 *
 * Each target platform must provide an `actual` implementation of this interface.
 * For most platforms (Android, iOS, Desktop), this will use the native file system.
 * For web, this can provide an OPFS-based implementation instead.
 */
expect object FileSystemProvider {
    /**
     * The platform-specific singleton instance of the [HostEnvironment].
     *
     * Maps [HostEnvironment.rootDir] to the appropriate OS-level application folder
     * (like `Context.filesDir` on Android, or OPFS root on web).
     */
    val hostEnv: HostEnvironment

    /**
     * The platform-specific default file system implementation.
     *
     * Typically maps to `FileSystem.SYSTEM` on native platforms, but can be
     * an OPFS-based implementation on web, or a mock for testing.
     */
    val fileSystem: FileSystem
}

/**
 * Convenience property to access the current [HostEnvironment].
 */
val HostEnv: HostEnvironment get() = FileSystemProvider.hostEnv

/**
 * Convenience property to access the current default [FileSystem].
 */
val DefaultFileSystem: FileSystem get() = FileSystemProvider.fileSystem

