package org.twonote.api.extensions

import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileRenameRequest
import org.twonote.api.models.FileWriteRequest
import org.twonote.api.models.Workspace

/**
 * Read the contents of a file as a UTF-8 string.
 *
 * @param path Relative path from the scope root.
 * @param global If true, accesses [org.twonote.api.HostEnvironment.globalDir]; otherwise, accesses the current workspace.
 * @return [Result] containing the file content or an IO/Security error.
 */
suspend inline fun TwoNoteKernel.getFile(path: String, global: Boolean = false): Result<String> {
    val scope = if (global) "global" else "workspace"
    return sendRequest<String>("org.twonote.io", "$scope.read", FileOperation(path))
}

/**
 * Read the contents of a file as a Byte array.
 *
 * @param path Relative path from the scope root.
 * @param global If true, accesses [org.twonote.api.HostEnvironment.globalDir]; otherwise, accesses the current workspace.
 * @return [Result] containing the file content or an IO/Security error.
 */
suspend inline fun TwoNoteKernel.getFileRaw(path: String, global: Boolean = false): Result<ByteArray> {
    val scope = if (global) "global" else "workspace"
    return sendRequest<ByteArray>("org.twonote.io", "$scope.read_raw", FileOperation(path))
}

/**
 * Write a UTF-8 string to a file, creating or overwriting it.
 *
 * @param path Destination path relative to the scope root.
 * @param content String data to persist.
 * @param global If true, targets [org.twonote.api.HostEnvironment.globalDir]; otherwise, targets the current workspace.
 * @return [Result] indicating success or failure.
 */
suspend inline fun TwoNoteKernel.writeFile(path: String, content: String, global: Boolean = false): Result<Unit> {
    val scope = if (global) "global" else "workspace"
    return sendRequest<Unit>("org.twonote.io", "$scope.write", FileWriteRequest(path, content))
}

/**
 * List names of files and directories at the specified path.
 *
 * @param path Directory path relative to the scope root.
 * @param global If true, lists [org.twonote.api.HostEnvironment.globalDir]; otherwise, lists the current workspace.
 * @return [Result] containing a [List] of file names.
 */
suspend fun TwoNoteKernel.listFiles(path: String, global: Boolean = false): Result<List<String>> {
    val scope = if (global) "global" else "workspace"
    return sendRequest<List<String>>("org.twonote.io", "$scope.list", FileOperation(path))
}

/**
 * Recursively list all file paths (not directories) under [path], relative to the workspace root.
 *
 * @param path Directory path relative to the workspace root. Use `"."` for the root.
 * @return [Result] containing a flat [List] of relative file paths.
 */
suspend fun TwoNoteKernel.listFilesRecursive(path: String = "."): Result<List<String>> {
    return sendRequest<List<String>>("org.twonote.io", "workspace.listRecursive", FileOperation(path))
}


/**
 * Delete a file or directory at the specified path.
 *
 * @param path Target path relative to the scope root.
 * @param global If true, targets [org.twonote.api.HostEnvironment.globalDir]; otherwise, targets the current workspace.
 * @return [Result] indicating success or failure.
 */
suspend inline fun TwoNoteKernel.deleteFile(path: String, global: Boolean = false): Result<Unit> {
    val scope = if (global) "global" else "workspace"
    return sendRequest<Unit>("org.twonote.io", "$scope.delete", FileOperation(path))
}

suspend inline fun TwoNoteKernel.createDirectory(directory:String, global: Boolean = false): Result<Unit> {
    val scope = if (global) "global" else "workspace"
    return sendRequest<Unit>("org.twonote.io", "$scope.mkdir", FileOperation(directory))
}
/**
 * Move or rename a file within the same storage scope.
 *
 * @param from Original path relative to the scope root.
 * @param to New path relative to the scope root.
 * @param global If true, operates in [org.twonote.api.HostEnvironment.globalDir]; otherwise, operates in the current workspace.
 * @return [Result] indicating success or failure.
 */
suspend inline fun TwoNoteKernel.renameFile(from: String, to: String, global: Boolean = false): Result<Unit> {
    val scope = if (global) "global" else "workspace"
    return sendRequest<Unit>("org.twonote.io", "$scope.rename", FileRenameRequest(from, to))
}

/**
 * Retrieve the list of all registered workspaces from system settings.
 *
 * @return [Result] containing a [List] of [Workspace] objects.
 */
suspend inline fun TwoNoteKernel.getWorkspaces(): Result<List<Workspace>> {
    return sendRequest<List<Workspace>>("org.twonote.io", "workspaces.get", Unit)
}

/**
 * Register a new workspace in the system settings.
 *
 * @param workspace The [Workspace] metadata and path to add.
 * @return [Result] indicating success or failure.
 */
suspend inline fun TwoNoteKernel.addWorkspace(workspace: Workspace): Result<Unit> {
    return sendRequest<Unit>("org.twonote.io", "workspaces.add", workspace)
}

/**
 * Remove a workspace from the registered list.
 *
 * @param path The absolute path of the workspace to remove.
 * @throws IllegalStateException If the [path] matches the currently active workspace.
 * @return [Result] indicating success or failure.
 */
suspend inline fun TwoNoteKernel.removeWorkspace(path: String): Result<Unit> {
    return sendRequest<Unit>("org.twonote.io", "workspaces.remove", path)
}

/**
 * Set the currently active workspace path and trigger a `workspace_switched` event.
 *
 * @param path The absolute path to set as the active workspace.
 * @return [Result] indicating success or failure.
 */
suspend inline fun TwoNoteKernel.setCurrentWorkspace(path: String): Result<Unit> {
    return sendRequest<Unit>("org.twonote.io", "workspaces.set", path)
}
