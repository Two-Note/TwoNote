package org.twonote.plugins.filetree

import androidx.compose.runtime.CompositionLocalProvider
import org.twonote.api.CoreUISlots
import org.twonote.api.LocalAppKernel
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.sendRequest
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta

/**
 * Registers the workspace file tree into the left sidebar via the UI plugin.
 * Declares capabilities for file operations, workspace management, and document creation.
 */
@AutoPlugin
class FileTreePlugin : Plugin {
    override val metadata = PluginMeta(
        name = "File Tree",
        description = "Workspace file tree sidebar",
        namespace = "org.twonote.components.filetree",
        version = "1.0.0",
        capabilities = listOf(
            "org.twonote.ui.open",
            "org.twonote.io.workspace.list",
            "org.twonote.io.workspace.mkdir",
            "org.twonote.io.workspace.delete",
            "org.twonote.io.workspace.rename",
            "org.twonote.io.workspaces.get",
            "org.twonote.io.workspaces.add",
            "org.twonote.io.workspaces.set",
            "org.twonote.io.workspaces.remove",
            "org.twonote.editor.open",
            "org.twonote.editor.getAvailableLayers",
            "org.twonote.editor.createDocument",
            "org.twonote.io.workspace.read",
            "org.twonote.io.workspace.write",
            "org.twonote.io.workspace.currentRoot",
        ),
        subscribedEvents = listOf("file_changed"),
        contracts = listOf(org.twonote.api.contracts.CoreContracts.FILE_TREE),
        dependencies = listOf(
            "org.twonote.ui@^1.0.0",
            "org.twonote.editor@^1.0.0",
            "org.twonote.io@^1.0.0",
            )
    )

    /**
     * Register the [WorkspaceFileTree] composable into the left sidebar slot.
     * @param kernel The kernel instance used to send the UI registration request
     *   and to provide [LocalAppKernel] to the composable tree.
     */
    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.LEFT_SIDEBAR,
                "id" to "twonote-filetree",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        WorkspaceFileTree(context = ctx)
                    }
                }
            )
        )
    }
}