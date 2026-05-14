package org.twonote.plugins.io

import okio.Path
import okio.Path.Companion.toPath

import org.twonote.api.CapabilityVisibility
import org.twonote.api.DefaultFileSystem
import org.twonote.api.HostEnv
import org.twonote.api.SecurityException
import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.FileEvent
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileRenameRequest
import org.twonote.api.models.FileWriteRequest
import org.twonote.api.models.Workspace
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest

@AutoPlugin
class IOPlugin: Plugin {

    override val metadata = PluginMeta(
        "IO",
        "Plugin to write and save files to workspace or global storage",
        "org.twonote.io",
        "1.0.0",
        publishedEvents = listOf("file_changed"),
    )

    override suspend fun load(kernel: TwoNoteKernel) {
        val fs = DefaultFileSystem

        // ==========================================
        // HELPER: GLOBAL SCOPE
        // ==========================================

        fun resolveGlobalPath(rawPath: String): Path {
            val root = HostEnv.globalDir.toString().toPath()
            val target = (root / rawPath).normalized()

            // Security: Prevent escaping the global root
            if (!target.toString().startsWith(root.toString())) {
                throw SecurityException("Global access denied: Path escapes root directory.")
            }

            return target
        }

        // ==========================================
        // HELPER: WORKSPACE SCOPE
        // ==========================================

        suspend fun getWorkspaceRoot(): Path {
            val savedPath = kernel.sendRequest<String>("org.twonote.settings", "read", "current_workspace_path")
                .getOrNull()

            // Fallback to defaultWorkspaceDir if no workspace is currently set
            return if (savedPath.isNullOrBlank()) {
                HostEnv.defaultWorkspaceDir.toString().toPath()
            } else {
                savedPath.toPath()
            }
        }

        suspend fun <T> executeInWorkspace(
            rawPath: String,
            action: String,
            block: suspend (Path) -> T
        ): T {
            val root = getWorkspaceRoot()
            val target = (root / rawPath).normalized()

            // Security: Prevent escaping the current workspace
            if (!target.toString().startsWith(root.toString())) {
                throw SecurityException("Workspace access denied: Path escapes workspace directory.")
            }

            return block(target).also {
                // Publish event on successful completion
                if (action != "read" && action != "list") {
                    kernel.publishEvent("file_changed", FileEvent(action, rawPath))
                }
            }
        }

        // ==========================================
        // 1. GLOBAL CAPABILITIES (Base: HostEnv.globalDir)
        // ==========================================

        kernel.registerCapability<FileOperation, List<String>>("global.list", CapabilityVisibility.PROTECTED) { req ->
            fs.list(resolveGlobalPath(req.path)).map { it.name }
        }

        kernel.registerCapability<FileOperation, String>("global.read", CapabilityVisibility.PROTECTED) { req ->
            fs.read(resolveGlobalPath(req.path)) { readUtf8() }
        }

        kernel.registerCapability<FileWriteRequest, Unit>("global.write", CapabilityVisibility.PROTECTED) { req ->
            fs.write(resolveGlobalPath(req.path)) { writeUtf8(req.content) }
        }

        kernel.registerCapability<FileRenameRequest, Unit>("global.rename", CapabilityVisibility.PROTECTED) { req ->
            val from = resolveGlobalPath(req.from)
            val to = resolveGlobalPath(req.to)
            fs.atomicMove(from, to)
        }

        kernel.registerCapability<FileOperation, Unit>("global.delete", CapabilityVisibility.PROTECTED) { req ->
            fs.delete(resolveGlobalPath(req.path))
        }

        // ==========================================
        // 2. WORKSPACE CAPABILITIES (Base: HostEnv.defaultWorkspaceDir)
        // ==========================================

        kernel.registerCapability<FileOperation, List<String>>("workspace.list", CapabilityVisibility.PUBLIC) { req ->
            executeInWorkspace(req.path, "list") { target ->
                fs.list(target).map { it.name }
            }
        }

        kernel.registerCapability<FileOperation, String>("workspace.read", CapabilityVisibility.PUBLIC) { req ->
            executeInWorkspace(req.path, "read") { target ->
                fs.read(target) { readUtf8() }
            }
        }

        kernel.registerCapability<FileWriteRequest, Unit>("workspace.write", CapabilityVisibility.PUBLIC) { req ->
            executeInWorkspace(req.path, "write") { target ->
                fs.write(target) { writeUtf8(req.content) }
            }
        }

        kernel.registerCapability<FileRenameRequest, Unit>("workspace.rename", CapabilityVisibility.PUBLIC) { req ->
            val root = getWorkspaceRoot()
            val from = (root / req.from).normalized()
            val to = (root / req.to).normalized()

            if (!from.toString().startsWith(root.toString()) || !to.toString().startsWith(root.toString())) {
                throw SecurityException("Rename failed: Paths must remain within workspace.")
            }

            fs.atomicMove(from, to)
            kernel.publishEvent("file_changed", FileEvent("rename", req.to))
        }

        kernel.registerCapability<FileOperation, Unit>("workspace.delete", CapabilityVisibility.PUBLIC) { req ->
            executeInWorkspace(req.path, "delete") { target ->
                fs.delete(target)
            }
        }

        // ==========================================
        // 3. WORKSPACE MANAGEMENT
        // ==========================================

        kernel.registerCapability<Unit, List<Workspace>>("workspaces.get", CapabilityVisibility.PUBLIC) {
            kernel.sendRequest<List<Workspace>>("org.twonote.settings", "read", "workspaces_list")
                .getOrDefault(emptyList())
        }

        kernel.registerCapability<Workspace, Unit>("workspaces.add", CapabilityVisibility.PUBLIC) { ws ->
            val current = kernel.sendRequest<List<Workspace>>("org.twonote.settings", "read", "workspaces_list")
                .getOrDefault(emptyList())

            kernel.sendRequest<Unit>(
                "org.twonote.settings",
                "write",
                mapOf(
                    "key" to "workspaces_list",
                    "value" to current + ws
                )
            )
        }

        kernel.registerCapability<String, Unit>("workspaces.remove", CapabilityVisibility.PUBLIC) { pathToRemove ->
            val currentActivePath = kernel.sendRequest<String>("org.twonote.settings", "read", "current_workspace_path")
                .getOrNull()

            if (currentActivePath == pathToRemove) {
                throw IllegalStateException("Cannot remove the currently active workspace. Please switch workspaces first.")
            }

            val currentWorkspaces = kernel.sendRequest<List<Workspace>>("org.twonote.settings", "read", "workspaces_list")
                .getOrDefault(emptyList())

            val updatedWorkspaces = currentWorkspaces.filter { it.path != pathToRemove }

            kernel.sendRequest<Unit>(
                "org.twonote.settings",
                "write",
                mapOf(
                    "key" to "workspaces_list",
                    "value" to updatedWorkspaces
                )
            )
        }

        kernel.registerCapability<String, Unit>("workspaces.set", CapabilityVisibility.PUBLIC) { path ->
            kernel.sendRequest<Unit>(
                "org.twonote.settings",
                "write",
                mapOf(
                    "key" to "current_workspace_path",
                    "value" to path
                )
            )

            kernel.publishEvent("file_changed", FileEvent("workspace_switched", path))
        }
    }
}
