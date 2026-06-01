package org.twonote.twonote

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview

import kotlinx.coroutines.launch

import org.twonote.api.CapabilityVisibility
import org.twonote.api.HostEnv
import org.twonote.api.PluginUIFactory
import org.twonote.api.UIContext
import org.twonote.api.extensions.registerCapability
import org.twonote.generated.GeneratedPluginManifest

import org.twonote.api.FileSystemProvider
import org.twonote.api.extensions.getSettingOrDefault
import org.twonote.api.models.SettingScope
import org.twonote.api.models.LogLevel
import org.twonote.kernel.logging.ConsoleLogger
import org.twonote.kernel.logging.FileLogger
import org.twonote.kernel.logging.CompositeLogger
import org.twonote.kernel.CoreTwoNoteKernel
import org.twonote.kernel.PluginManager
import org.twonote.shared.intents.AppIntentBridge
import org.twonote.twonote.intents.installBrowserIntentHandling

@Preview(
    uiMode = 0x20, // Dark mode
    name = "DefaultPreviewDark"
)
@Preview(
    uiMode = 0x10, // Light mode
    name = "DefaultPreviewLight"
)

@Composable
@Preview
fun App() {
    val kernel = remember {
        val consoleLogger = ConsoleLogger()
        val fileLogger = FileLogger(
            fs = FileSystemProvider.fileSystem,
            logFile = HostEnv.rootDir / "app.log"
        )
        CoreTwoNoteKernel(logger = CompositeLogger(listOf(consoleLogger, fileLogger)))
    }

    LaunchedEffect(kernel) {
        val levelStr = kernel.getSettingOrDefault("log_level", "INFO", SettingScope.GLOBAL) as String
        val level = try {
            LogLevel.valueOf(levelStr.uppercase())
        } catch (e: Exception) {
            LogLevel.INFO
        }

        val composite = kernel.logger as? CompositeLogger
        composite?.loggers?.forEach { logger ->
            when (logger) {
                is ConsoleLogger -> logger.minLevel = level
                is FileLogger -> logger.minLevel = level
            }
        }
        kernel.logger.i("Log level set to $level from settings", context = "org.twonote.kernel")
    }

    val pluginManager = remember { PluginManager(kernel) }
    val manifest = remember { GeneratedPluginManifest() }

    var rootUiFactory by remember { mutableStateOf<PluginUIFactory?>(null) }

    DisposableEffect(kernel) {
        onDispose { kernel.shutdown() }
    }

    LaunchedEffect(Unit) {
        HostEnv.ensureDirectoriesExist()

        kernel.registerCapability<Map<String, Any>, Boolean>(
            "org.twonote.system.claim_root",
            CapabilityVisibility.PROTECTED
        ) { payloadRaw ->
            val payload = payloadRaw as? Map<*, *> ?: return@registerCapability false
            val factory = payload["factory"] as? PluginUIFactory

            if (factory != null) {
                rootUiFactory = factory
                true
            } else {
                false
            }
        }


        installBrowserIntentHandling(kernel)

        pluginManager.start(manifest.getPlugins())
        kernel.publishEvent("org.twonote.system.booted", Unit)


        AppIntentBridge.installDispatchHandler(kernel.kernelScope) { rawUri ->
            pluginManager.dispatchIntent(rawUri)
        }
    }

    MaterialTheme {
        if (rootUiFactory != null) {
            rootUiFactory!!.Render(UIContext())
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
    }
}