package org.twonote.plugins.info

import androidx.compose.runtime.CompositionLocalProvider
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.CapabilityVisibility
import org.twonote.api.CoreUISlots
import org.twonote.api.LocalAppKernel
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.logI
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
        capabilities = listOf(
            "org.twonote.ui.open",
            "org.twonote.editor.open",
            "org.twonote.editor.getAvailableLayers",
            "org.twonote.editor.createDocument",
            "org.twonote.io.workspace.read",
            "org.twonote.io.workspace.write",
        ),
        dependencies = listOf(
            "org.twonote.ui@^1.0.0",
            "org.twonote.editor@^1.0.0",
            "org.twonote.io@^1.0.0",
        ),
    )

    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.logI("InfoPlugin loading")

        kernel.registerCapability<Unit, String>(name = "version", visibility = CapabilityVisibility.PUBLIC) {
            val versionInfo = """
                Version: ${BuildConfig.APP_VERSION}
                Branch: ${BuildConfig.GIT_BRANCH}
                Commit: ${BuildConfig.GIT_SHA}
            """.trimIndent()

            versionInfo
        }

        kernel.logI("Registered version capability; opening UI slots")

        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.CENTER,
                "id" to "twonote-info-tab",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        InfoScreen(context = ctx)
                    }
                }
            )
        )
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.CENTER,
                "id" to "twonote-info-tab-2",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        InfoScreen(context = ctx)
                    }
                }
            )
        )
        /*kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.POPUP,
                "id" to "twonote-info-popup",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        InfoScreen(context = ctx)
                    }
                },
                "payload" to mapOf("title" to "TwoNote System Status")
            )
        )*/
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.LEFT_SIDEBAR,
                "id" to "twonote-info-tab",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        InfoScreen(context = ctx)
                    }
                }
            )
        )
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.RIGHT_SIDEBAR,
                "id" to "twonote-info-tab",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        InfoScreen(context = ctx)
                    }
                }
            )
        )
        kernel.logI("InfoPlugin loaded")
    }
}
