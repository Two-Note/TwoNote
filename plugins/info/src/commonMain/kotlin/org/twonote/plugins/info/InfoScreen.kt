package org.twonote.plugins.info

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.twonote.api.LocalAppKernel
import org.twonote.api.UIContext
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.CreateDocumentRequest
import org.twonote.api.models.EditorOpenRequest
import org.twonote.api.models.LayerPluginInfo
import org.twonote.api.models.LayerType
import org.twonote.components.ButtonType
import org.twonote.components.TwoNoteButton

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InfoScreen(context: UIContext) {
    val kernel = LocalAppKernel.current
    val scope = rememberCoroutineScope()
    val translations = rememberPluginTranslations()

    val kernelVersion by produceState(initialValue = translations[I18nKeys.fetching]) {
        try {
            val response = kernel.sendRequest<String>(
                targetNamespace = "org.twonote.info",
                action = "version",
                payload = Unit
            )
            value = response.getOrThrow()
        } catch (e: Exception) {
            value = e.message ?: translations[I18nKeys.somethingWentWrong]
        }
    }

    val availableLayers by produceState<List<LayerPluginInfo>?>(initialValue = null) {
        value = kernel.sendRequest<List<LayerPluginInfo>>(
            targetNamespace = "org.twonote.editor",
            action = "getAvailableLayers",
            payload = Unit,
        ).getOrNull()
    }

    var fileName by remember { mutableStateOf("") }
    var extraLayerIds by remember { mutableStateOf(setOf<String>()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isStatusError by remember { mutableStateOf(false) }

    val mainLayers = remember(availableLayers) {
        availableLayers?.filter { it.layerType == LayerType.MAIN } ?: emptyList()
    }

    val toggleableLayers = remember(availableLayers) {
        availableLayers?.filter { it.layerType != LayerType.MAIN }
            ?.groupBy { it.layerType } ?: emptyMap()
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(shape = RoundedCornerShape(size = 16.dp))
                .background(color = MaterialTheme.colorScheme.surfaceVariant)
                .padding(all = 32.dp)
                .fillMaxWidth(0.6f)
        ) {
            Text(
                text = translations[I18nKeys.systemStatus],
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = kernelVersion,
                style = MaterialTheme.typography.bodyLarge
            )

            Spacer(modifier = Modifier.height(24.dp))

            // File name input
            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text(translations[I18nKeys.fileName]) },
                placeholder = { Text(translations[I18nKeys.fileNamePlaceholder]) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(size = 12.dp),
            )

            // -- Layer selection ------------------------------------------------
            if (availableLayers != null) {
                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = translations[I18nKeys.layers],
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(6.dp))

                // Always-on MAIN layers (not toggleable)
                if (mainLayers.isNotEmpty()) {
                    Text(
                        text = translations[I18nKeys.includedAlways],
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    mainLayers.forEach { layer ->
                        FilterChip(
                            selected = true,
                            onClick = { /* MAIN layers are mandatory */ },
                            label = { Text(layer.localizedDisplayName?.resolve() ?: layer.displayName) },
                            enabled = false,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Toggleable layers (background / overlay)
                for ((layerType, layers) in toggleableLayers.entries) {
                    val label = when (layerType) {
                        LayerType.BACKGROUND -> translations[I18nKeys.layerBackground]
                        LayerType.OVERLAY -> translations[I18nKeys.layerOverlay]
                        else -> continue
                    }

                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        layers.forEach { layer ->
                            val isSelected = layer.pluginId in extraLayerIds
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    extraLayerIds = if (isSelected) {
                                        extraLayerIds - layer.pluginId
                                    } else {
                                        extraLayerIds + layer.pluginId
                                    }
                                },
                                label = { Text(layer.localizedDisplayName?.resolve() ?: layer.displayName) },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                }
            } else {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = translations[I18nKeys.loadingLayers],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // -- Action buttons ------------------------------------------------
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                TwoNoteButton(
                    onClick = {
                        val name = fileName.trim()
                        if (name.isBlank()) return@TwoNoteButton
                        scope.launch {
                            isStatusError = false
                            statusMessage = translations[I18nKeys.creating]
                            try {
                                val allPluginIds = mainLayers.map { it.pluginId } + extraLayerIds

                                if (allPluginIds.isEmpty()) {
                                    isStatusError = true
                                    statusMessage = translations[I18nKeys.noLayersAvailable]
                                    return@launch
                                }

                                val result = kernel.sendRequest<Boolean>(
                                    targetNamespace = "org.twonote.editor",
                                    action = "createDocument",
                                    payload = CreateDocumentRequest(
                                        filePath = name,
                                        layers = allPluginIds,
                                    ),
                                )
                                if (result.getOrNull() == true) {
                                    isStatusError = false
                                    statusMessage = translations[I18nKeys.createdAndOpened, name]
                                } else {
                                    result.getOrElse {e -> kernel.logE("Failed to create: $name",e)}
                                    isStatusError = true
                                    statusMessage = translations[I18nKeys.failedToCreate, name]
                                }
                            } catch (e: Exception) {
                                isStatusError = true
                                statusMessage = translations[I18nKeys.errorPrefix, e.message ?: ""]
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = fileName.isNotBlank(),
                    text = translations[I18nKeys.newFile],
                    type = ButtonType.SECONDARY
                )

                TwoNoteButton(
                    onClick = {
                        val name = fileName.trim()
                        if (name.isBlank()) return@TwoNoteButton
                        scope.launch {
                            isStatusError = false
                            statusMessage = translations[I18nKeys.opening]
                            try {
                                val result = kernel.sendRequest<Boolean>(
                                    targetNamespace = "org.twonote.editor",
                                    action = "open",
                                    payload = EditorOpenRequest(name),
                                )
                                if (result.getOrNull() == true) {
                                    isStatusError = false
                                    statusMessage = translations[I18nKeys.opened, name]
                                } else {
                                    result.getOrElse {e -> kernel.logE("Failed to open: $name",e)}
                                    isStatusError = true
                                    statusMessage = translations[I18nKeys.failedToOpen, name]
                                }
                            } catch (e: Exception) {
                                isStatusError = true
                                statusMessage = translations[I18nKeys.errorPrefix, e.message ?: ""]
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = fileName.isNotBlank(),
                    text = translations[I18nKeys.openFile],
                    type = ButtonType.PRIMARY
                )
            }

            // -- Status feedback -----------------------------------------------
            if (statusMessage != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = statusMessage!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isStatusError)
                        MaterialTheme.colorScheme.error
                    else
                        MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
