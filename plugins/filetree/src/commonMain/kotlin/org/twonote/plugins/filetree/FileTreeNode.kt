package org.twonote.plugins.filetree

import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.listFiles

/**
 * A node in the file tree representing a file or directory.
 *
 * @param name Display name (last component of [fullPath]).
 * @param fullPath Relative path from the workspace root; `"."` denotes the root.
 * @param isDirectory True for directories.
 * @param children Child nodes — empty for files, populated for directories.
 */
data class FileNode(
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val children: MutableList<FileNode> = mutableListOf()
)

/**
 * Collects all descendant file paths under [currentPath].
 *
 * Directories that fail to list are included as leaf paths.
 *
 * @return Flat list of all descendant file paths.
 */
suspend fun getAllFilesRecursively(kernel: TwoNoteKernel, currentPath: String): List<String> {
    val allFiles = mutableListOf<String>()
    try {
        val items = kernel.listFiles(path = currentPath).getOrThrow()
        for (item in items) {
            val nextPath = if (currentPath == ".") item else "$currentPath/$item"
            val subFiles = getAllFilesRecursively(kernel, currentPath = nextPath)
            allFiles.addAll(elements = subFiles)
        }
    } catch (e: Exception) {
        allFiles.add(currentPath)
    }
    return allFiles
}

/**
 * Builds a recursive [FileNode] tree for the directory at [currentPath].
 *
 * Items that fail to list are returned as leaf file nodes. Children are sorted
 * directories-first, then alphabetically by name.
 *
 * @param currentPath Directory to scan relative to the workspace root. Defaults to `"."`.
 * @return Root [FileNode] representing the directory structure.
 */
suspend fun buildFileTree(kernel: TwoNoteKernel, currentPath: String = "."): FileNode {
    val nodeName = currentPath.substringAfterLast(delimiter = "/")
    try {
        val items = kernel.listFiles(path = currentPath).getOrThrow()
        val currentFolder = FileNode(name = nodeName, fullPath = currentPath, isDirectory = true)
        for (item in items) {
            val nextPath = if (currentPath == ".") item else "$currentPath/$item"
            val childNode = buildFileTree(kernel, currentPath = nextPath)
            currentFolder.children.add(childNode)
        }
        currentFolder.children.sortWith(comparator = compareBy({ !it.isDirectory }, { it.name }))
        return currentFolder
    } catch (e: Exception) {
        return FileNode(name = nodeName, fullPath = currentPath, isDirectory = false)
    }
}
