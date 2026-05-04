package org.twonote.plugins.info

import androidx.compose.runtime.CompositionLocalProvider
import org.twonote.shared.AutoPlugin
import org.twonote.shared.CapabilityVisibility
import org.twonote.shared.LocalAppKernel
import org.twonote.shared.Plugin
import org.twonote.shared.PluginMeta
import org.twonote.shared.PluginUIFactory
import org.twonote.shared.TwoNoteKernel
import org.twonote.shared.registerCapability
import org.twonote.shared.sendRequest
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
