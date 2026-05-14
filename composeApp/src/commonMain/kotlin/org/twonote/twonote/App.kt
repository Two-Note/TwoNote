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
import org.twonote.api.PluginUIFactory
import org.twonote.api.UIContext
import org.twonote.api.extensions.registerCapability
import org.twonote.api.HostEnv
import org.twonote.icons.AppSvgIcon

import org.twonote.generated.GeneratedPluginManifest

import org.twonote.kernel.CoreTwoNoteKernel
import org.twonote.kernel.PluginManager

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