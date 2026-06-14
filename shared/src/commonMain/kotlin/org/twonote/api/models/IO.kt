package org.twonote.api.models

import kotlinx.serialization.Serializable

/**
 * Parameters for basic file operations that only require a target location.
 *
 * @param path The relative path within the storage scope (global or workspace).
 */
data class FileOperation(val path: String)

/**
 * Parameters for creating or overwriting a file with string content.
 *
 * @param path The destination path relative to the scope root.
 * @param content The UTF-8 string data to persist.
 */
data class FileWriteRequest(val path: String, val content: String)

/**
 * Parameters for moving or renaming a file within the same storage scope.
 *
 * @param from The current path of the source file.
 * @param to The target destination path.
 */
data class FileRenameRequest(val from: String, val to: String)

/**
 * Represents a file system change notification published by the IO system.
 *
 * @param action The type of change (e.g., "write", "delete", "rename", "workspace_switched").
 * @param path The path affected by the change.
 * @param source The namespace of the plugin that triggered the change, or null when emitted
 *   by the IO plugin itself (i.e. originating from user or editor action).
 */
data class FileEvent(val action: String, val path: String, val source: String? = null)

/**
 * Represents a workspace entry including its display metadata and physical location.
 *
 * @param name The user-defined display name for the workspace.
 * @param path The absolute path to the workspace directory on the host system.
 */
@Serializable
data class Workspace(val name: String, val path: String)
