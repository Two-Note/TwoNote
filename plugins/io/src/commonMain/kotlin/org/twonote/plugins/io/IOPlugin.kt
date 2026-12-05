package org.twonote.plugins.io

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
import org.twonote.api.existsAsync
import org.twonote.api.readAsync
import org.twonote.api.writeAsync
import org.twonote.api.deleteAsync
import org.twonote.api.listAsync
import org.twonote.api.listRecursiveAsync
import org.twonote.api.models.FileWriteBytesRequest

@Serializable
data class WorkspaceConfig(
    val currentPath: String? = null,
    val workspaces: List<Workspace> = emptyList()
)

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
        val json = Json { ignoreUnknownKeys = true }
        val workspaceConfigPath = HostEnv.globalDir / "workspace.json"

        suspend fun readWorkspaceConfig(): WorkspaceConfig {
            return if (fs.existsAsync(workspaceConfigPath)) {
                val content = fs.readAsync(workspaceConfigPath).decodeToString()
                json.decodeFromString<WorkspaceConfig>(content)
            } else {
                WorkspaceConfig()
            }
        }

        suspend fun writeWorkspaceConfig(config: WorkspaceConfig) {
            val content = json.encodeToString(config)
            fs.writeAsync(workspaceConfigPath, content.encodeToByteArray())
        }

        // ==========================================
        // HELPER: GLOBAL SCOPE
        // ==========================================

        fun isWithinRoot(root: Path, target: Path): Boolean {
            val rootStr = root.normalized().toString().trimEnd('/', '\\')
            val targetStr = target.normalized().toString()
            return targetStr == rootStr ||
                targetStr.startsWith("$rootStr/") ||
                targetStr.startsWith("$rootStr\\")
        }

        fun resolveGlobalPath(rawPath: String, callerNamespace: String): Path {
            val root = HostEnv.globalDir.toString().toPath().normalized()
            val target = (root / rawPath).normalized()

            if (!isWithinRoot(root, target)) {
                throw SecurityException("Global access denied: Path escapes root directory.")
            }

            val pluginsRoot = (root / "plugins").normalized()
            if (isWithinRoot(pluginsRoot, target) && callerNamespace != "org.twonote.plugin-loader" && callerNamespace != "org.twonote.system") {
                throw SecurityException("Global access denied: 'plugins/' directory is restricted to the plugin loader.")
            }

            return target
        }

        // ==========================================
        // HELPER: WORKSPACE SCOPE
        // ==========================================

        suspend fun getWorkspaceRoot(): Path {
            val config = readWorkspaceConfig()
            val savedPath = config.currentPath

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
            val root = getWorkspaceRoot().normalized()
            val target = (root / rawPath).normalized()

            if (!isWithinRoot(root, target)) {
                throw SecurityException("Workspace access denied: Path escapes workspace directory.")
            }

            return block(target).also {
                if (action != "read" && action != "list") {
                    kernel.publishEvent("file_changed", FileEvent(action, rawPath))
                }
            }
        }

        // ==========================================
        // 1. GLOBAL CAPABILITIES
        // ==========================================

        kernel.registerCapability<FileOperation, List<String>>("global.list", CapabilityVisibility.PROTECTED) { req ->
            fs.listAsync(resolveGlobalPath(req.path, callerNamespace)).map { it.name }
        }

        kernel.registerCapability<FileOperation, String>("global.read", CapabilityVisibility.PROTECTED) { req ->
            fs.readAsync(resolveGlobalPath(req.path, callerNamespace)).decodeToString()
        }

        kernel.registerCapability<FileOperation, ByteArray>("global.read_raw", CapabilityVisibility.PROTECTED) { req ->
            fs.readAsync(resolveGlobalPath(req.path, callerNamespace))
        }

        kernel.registerCapability<FileWriteRequest, Unit>("global.write", CapabilityVisibility.PROTECTED) { req ->
            fs.writeAsync(resolveGlobalPath(req.path, callerNamespace), req.content.encodeToByteArray())
        }

        kernel.registerCapability<FileWriteBytesRequest, Unit>("global.write_raw", CapabilityVisibility.PROTECTED) { req ->
            fs.writeAsync(resolveGlobalPath(req.path, callerNamespace), req.content)
        }

        kernel.registerCapability<FileRenameRequest, Unit>("global.rename", CapabilityVisibility.PROTECTED) { req ->
            val from = resolveGlobalPath(req.from, callerNamespace)
            val to = resolveGlobalPath(req.to, callerNamespace)
            fs.atomicMove(from, to)
        }

        kernel.registerCapability<FileOperation, Unit>("global.delete", CapabilityVisibility.PROTECTED) { req ->
            fs.deleteAsync(resolveGlobalPath(req.path, callerNamespace))
        }

        kernel.registerCapability<FileOperation, Unit>("global.mkdir", CapabilityVisibility.PROTECTED) { req ->
            fs.createDirectory(resolveGlobalPath(req.path, callerNamespace))
        }

        // ==========================================
        // 2. WORKSPACE CAPABILITIES
        // ==========================================

        kernel.registerCapability<FileOperation, List<String>>("workspace.list", CapabilityVisibility.PROTECTED) { req ->
            executeInWorkspace(req.path, "list") { target ->
                fs.listAsync(target).map { it.name }
            }
        }

        kernel.registerCapability<FileOperation, List<String>>("workspace.listRecursive", CapabilityVisibility.PROTECTED) { req ->
            executeInWorkspace(req.path, "list") { target ->
                fs.listRecursiveAsync(target).map { it.toString().removePrefix(getWorkspaceRoot().toString() + "/") }
            }
        }

        kernel.registerCapability<FileOperation, String>("workspace.read", CapabilityVisibility.PROTECTED) { req ->
            executeInWorkspace(req.path, "read") { target ->
                fs.readAsync(target).decodeToString()
            }
        }

        kernel.registerCapability<FileOperation, ByteArray>("workspace.read_raw", CapabilityVisibility.PROTECTED) { req ->
            executeInWorkspace(req.path, "read") { target ->
                fs.readAsync(target)
            }
        }

        kernel.registerCapability<FileOperation, ByteArray>("workspace.readBytes", CapabilityVisibility.PROTECTED) { req ->
            executeInWorkspace(req.path, "read") { target ->
                fs.readAsync(target)
            }
        }

        kernel.registerCapability<FileWriteRequest, Unit>("workspace.write", CapabilityVisibility.PROTECTED) { req ->
            executeInWorkspace(req.path, "write") { target ->
                fs.writeAsync(target, req.content.encodeToByteArray())
            }
        }

        kernel.registerCapability<FileWriteBytesRequest, Unit>("workspace.writeBytes", CapabilityVisibility.PROTECTED) { req ->
            executeInWorkspace(req.path, "write") { target ->
                fs.writeAsync(target, req.content)
            }
        }

        kernel.registerCapability<FileRenameRequest, Unit>("workspace.rename", CapabilityVisibility.PROTECTED) { req ->
            val root = getWorkspaceRoot()
            val from = (root / req.from).normalized()
            val to = (root / req.to).normalized()

            if (!from.toString().startsWith(root.toString()) || !to.toString().startsWith(root.toString())) {
                throw SecurityException("Rename failed: Paths must remain within workspace.")
            }

            fs.atomicMove(from, to)
            kernel.publishEvent("file_changed", FileEvent("rename", req.to, oldPath = req.from))
        }

        kernel.registerCapability<FileOperation, Unit>("workspace.delete", CapabilityVisibility.PROTECTED) { req ->
            executeInWorkspace(req.path, "delete") { target ->
                fs.deleteAsync(target)
            }
        }

        kernel.registerCapability<FileOperation, Unit>("workspace.mkdir", CapabilityVisibility.PROTECTED) { req ->
            executeInWorkspace(req.path, "mkdir") { target ->
                fs.createDirectory(target)
            }
        }

        // ==========================================
        // 3. WORKSPACE MANAGEMENT
        // ==========================================

        kernel.registerCapability<Unit, List<Workspace>>("workspaces.get", CapabilityVisibility.PROTECTED) {
            readWorkspaceConfig().workspaces
        }

        kernel.registerCapability<Workspace, Unit>("workspaces.add", CapabilityVisibility.PROTECTED) { ws ->
            val config = readWorkspaceConfig()
            writeWorkspaceConfig(config.copy(workspaces = config.workspaces + ws))
        }

        kernel.registerCapability<String, Unit>("workspaces.remove", CapabilityVisibility.PROTECTED) { pathToRemove ->
            val config = readWorkspaceConfig()

            if (config.currentPath == pathToRemove) {
                throw IllegalStateException("Cannot remove the currently active workspace. Please switch workspaces first.")
            }

            writeWorkspaceConfig(config.copy(workspaces = config.workspaces.filter { it.path != pathToRemove }))
        }

        kernel.registerCapability<String, Unit>("workspaces.set", CapabilityVisibility.PROTECTED) { path ->
            writeWorkspaceConfig(readWorkspaceConfig().copy(currentPath = path))
            kernel.publishEvent("file_changed", FileEvent("workspace_switched", path))
        }

        kernel.registerCapability<Unit, String>("workspace.currentRoot", CapabilityVisibility.PROTECTED) {
            getWorkspaceRoot().toString()
        }
    }
}
