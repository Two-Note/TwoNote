package org.twonote.plugins.info

import androidx.compose.runtime.CompositionLocalProvider
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.CapabilityVisibility
import org.twonote.api.LocalAppKernel
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest
import twonote.plugins.info.BuildConfig

@AutoPlugin
class InfoPlugin : Plugin {
    override val metadata = PluginMeta(
        name = "App Info",
        description = "Provides app info like version",
        namespace = "org.twonote.info",
        version = "1.0.0",
        capabilities = listOf("org.twonote.ui.open"),
        dependencies = listOf("org.twonote.ui@^1.0.0")
    )

    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.registerCapability<Unit, String>("version", CapabilityVisibility.PUBLIC) {
            val versionInfo = """
                Version: ${BuildConfig.APP_VERSION}
                Branch: ${BuildConfig.GIT_BRANCH}
                Commit: ${BuildConfig.GIT_SHA}
            """.trimIndent()

            versionInfo
        }

        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to "center",
                "id" to "twonote-info-tab",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(LocalAppKernel provides kernel) {
                        InfoScreen(ctx)
                    }
                }
            )
        )
    }
}
