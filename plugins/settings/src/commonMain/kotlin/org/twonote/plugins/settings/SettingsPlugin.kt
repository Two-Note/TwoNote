package org.twonote.plugins.settings

import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.FileEvent
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta

@AutoPlugin
class SettingsPlugin : Plugin {

    override val metadata = PluginMeta(
        name = "Settings",
        description = "Persistent global and workspace settings with encrypted secrets",
        namespace = "org.twonote.settings",
        version = "1.0.0",
        dependencies = listOf("org.twonote.io@^1.0.0"),
        capabilities = listOf(
            "org.twonote.io.global.*",
            "org.twonote.io.workspace.*",
        ),
        subscribedEvents = listOf("file_changed"),
    )

    override suspend fun load(kernel: TwoNoteKernel) {
        val invalidateWorkspaceCache = kernel.registerSettingsCapabilities(
            globalSettingsPath = "settings.json",
            workspaceSettingsRelPath = ".twonote/settings.json",
        )

        kernel.registerSecretsCapabilities()
        kernel.registerSchemaCapabilities()

        kernel.subscribe("file_changed") { event: FileEvent ->
            if (event.action == "workspace_switched") {
                invalidateWorkspaceCache()
            }
        }
    }
}
