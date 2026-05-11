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
import okio.Path
import org.twonote.api.*
import org.twonote.generated.GeneratedPluginManifest
import org.twonote.kernel.CoreTwoNoteKernel
import org.twonote.kernel.PluginManager
import org.twonote.api.registerCapability
import org.twonote.api.HostEnv
import org.twonote.icons.AppSvgIcon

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
    val kernel = remember { CoreTwoNoteKernel() }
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

        kernel.registerCapability<Unit, Path>("org.twonote.system.dir.root", CapabilityVisibility.PUBLIC) { _ ->
            HostEnv.rootDir
        }

        kernel.registerCapability<Unit, Path>("org.twonote.system.dir.cache", CapabilityVisibility.PUBLIC) { _ ->
            HostEnv.cacheDir
        }

        kernel.registerCapability<Unit, Path>("org.twonote.system.dir.settings", CapabilityVisibility.PUBLIC) { _ ->
            HostEnv.settingsDir
        }

        kernel.registerCapability<Unit, Path>("org.twonote.system.dir.data", CapabilityVisibility.PUBLIC) { _ ->
            HostEnv.dataDir
        }

        kernel.kernelScope.launch {
            pluginManager.start(manifest.getPlugins())
            kernel.publishEvent("org.twonote.system.booted", emptyMap<String, Any>())
        }
    }

    MaterialTheme {
        if (rootUiFactory != null) {
            rootUiFactory!!.Render(UIContext())
            AppSvgIcon(name = "fullscreen")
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