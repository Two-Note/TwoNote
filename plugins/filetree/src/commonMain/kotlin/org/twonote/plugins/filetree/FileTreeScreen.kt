package org.twonote.plugins.filetree

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.twonote.api.LocalAppKernel
import org.twonote.api.UIContext
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileEvent
import org.twonote.api.models.LayerPluginInfo

/**
 * Root composable for the file tree sidebar.
 *
 * Loads the file tree from the current workspace, subscribes to `file_changed` events
 * for live refreshes, and renders the workspace bar (desktop only), creation bar,
 * and file list.
 *
 * @param context Plugin UI context provided by the host.
 */
@Composable
fun WorkspaceFileTree(context: UIContext) {
    val kernel = LocalAppKernel.current
    var errorMessage by remember { mutableStateOf<String?>(value = null) }
    var refreshCount by remember { mutableStateOf(0) }

    DisposableEffect(Unit) {
        val subscription = kernel.subscribe<FileEvent>("file_changed") {
            refreshCount++
        }
        onDispose { subscription.cancel() }
    }

    val expandedPaths = rememberSaveable { mutableStateListOf<String>() }

    val rootNode by produceState<FileNode?>(initialValue = null, key1 = refreshCount) {
        errorMessage = null
        try {
            value = buildFileTree(kernel, currentPath = ".")
        } catch (e: Exception) {
            errorMessage = e.message ?: "Unknown Error occurred"
        }
    }

    val availableLayers by produceState<List<String>?>(initialValue = null) {
        value = kernel.sendRequest<List<LayerPluginInfo>>(
            targetNamespace = "org.twonote.editor",
            action = "getAvailableLayers",
            payload = Unit,
        ).getOrNull()?.map { it.pluginId }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        when {
            errorMessage != null -> {
                Text(
                    text = errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(16.dp),
                )
            }
            rootNode == null -> { CircularProgressIndicator(modifier = Modifier.align(Alignment.Center)) }
            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (isDesktop()) {
                        WorkspaceBar()
                    }
                    NewFileFolderBar(
                        availableLayers = availableLayers,
                        onRefreshTree = { refreshCount++ },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider()

                    LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp)) {
                        items(
                            items = rootNode!!.children,
                            key = { it.fullPath }
                        ) { childNode ->
                            FileTreeNodeView(
                                node = childNode,
                                depth = 0,
                                expandedPaths = expandedPaths,
                                availableLayers = availableLayers,
                                onRefreshTree = { refreshCount++ }
                            )
                        }
                    }
                }
            }
        }
    }
}
