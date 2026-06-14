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
import org.twonote.api.models.LogLevel
import org.twonote.kernel.logging.ConsoleLogger
import org.twonote.kernel.logging.FileLogger
import org.twonote.kernel.logging.CompositeLogger
import org.twonote.kernel.CoreTwoNoteKernel
import org.twonote.kernel.PluginManager
import org.twonote.shared.intents.AppIntentBridge
import org.twonote.twonote.intents.installBrowserIntentHandling
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive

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

        // Read log level directly from settings.json before plugins start,
        // bypassing the plugin system (CoreTwoNoteKernel.sendRequestInternal always
        // throws SecurityException for direct callers without a scoped context).
        val settingsPath = HostEnv.globalDir / "settings.json"
        val levelStr = try {
            val content = FileSystemProvider.fileSystem.read(settingsPath) { readUtf8() }
            val root = Json.parseToJsonElement(content).jsonObject
            val sysNs = root["org.twonote.system"]?.jsonObject
            (sysNs?.get("log_level") as? JsonPrimitive)?.content ?: "INFO"
        } catch (_: Exception) { "INFO" }
        val level = try { LogLevel.valueOf(levelStr.uppercase()) } catch (_: Exception) { LogLevel.INFO }
        val composite = kernel.logger as? CompositeLogger
        composite?.loggers?.forEach { logger ->
            when (logger) {
                is ConsoleLogger -> logger.minLevel = level
                is FileLogger    -> logger.minLevel = level
            }
        }
        kernel.logger.i("Log level set to $level (read from settings.json)", context = "org.twonote.kernel")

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