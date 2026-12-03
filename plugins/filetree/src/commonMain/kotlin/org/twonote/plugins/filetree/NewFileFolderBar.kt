package org.twonote.plugins.filetree

import androidx.compose.foundation.layout.*
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.twonote.api.LocalAppKernel
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.createDirectory
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.CreateDocumentRequest
import org.twonote.components.ButtonType
import org.twonote.components.ToolbarButton
import org.twonote.components.TwoNoteButton
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize

/**
 * Toolbar with icon buttons to create new files and folders.
 *
 * Each button opens a dialog that collects a name and dispatches the creation request.
 *
 * @param availableLayers Plugin IDs of available editor layers. `null` or empty disables file creation.
 * @param onRefreshTree Invoked after a successful creation to reload the tree.
 */
@Composable
fun NewFileFolderBar(
    availableLayers: List<String>?,
    onRefreshTree: () -> Unit,
) {
    val kernel = LocalAppKernel.current
    val scope = rememberCoroutineScope()
    val translations = rememberPluginTranslations()

    var showFileDialog by remember { mutableStateOf(false) }
    var showFolderDialog by remember { mutableStateOf(false) }

    var inputName by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("") }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        ToolbarButton(
            onClick = {
                inputName = ""
                statusMessage = ""
                showFileDialog = true
            },
            iconName = "newNote",
            tooltip = translations[I18nKeys.newNote],
            iconTint = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.width(12.dp))

        ToolbarButton(
            onClick = {
                inputName = ""
                statusMessage = ""
                showFolderDialog = true
            },
            iconName = "newFolder",
            tooltip = translations[I18nKeys.newFolder],
            iconTint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (showFileDialog) {
        NewItemDialog(
            title = translations[I18nKeys.createNewFile],
            placeholder = translations[I18nKeys.fileName],
            input = inputName,
            onInputChange = { inputName = it },
            status = statusMessage,
            isDirectory = false,
            onCreate = {
                val name = inputName.trim()
                if (name.isBlank()) return@NewItemDialog
                val fileName = if (name.endsWith(".md")) name else "$name.md"
                val layerIds = availableLayers
                if (layerIds.isNullOrEmpty()) {
                    statusMessage = "No layers available"
                    return@NewItemDialog
                }
                scope.launch {
                    try {
                        val result = kernel.sendRequest<Boolean>(
                            targetNamespace = "org.twonote.editor",
                            action = "createDocument",
                            payload = CreateDocumentRequest(
                                filePath = fileName,
                                layers = layerIds,
                            ),
                        )
                        if (result.getOrNull() == true) {
                            showFileDialog = false
                            onRefreshTree()
                        } else {
                            statusMessage = "Failed to create file."
                        }
                    } catch (e: Exception) {
                        statusMessage = "Error: ${e.message}"
                    }
                }
            },
            onDismiss = { showFileDialog = false },
        )
    }

    if (showFolderDialog) {
        NewItemDialog(
            title = translations[I18nKeys.createNewFolder],
            placeholder = translations[I18nKeys.folderName],
            input = inputName,
            onInputChange = { inputName = it },
            status = statusMessage,
            isDirectory = true,
            onCreate = {
                val name = inputName.trim()
                if (name.isBlank()) return@NewItemDialog
                scope.launch {
                    try {
                        val result = kernel.createDirectory(directory = name)
                        if (result.isSuccess) {
                            showFolderDialog = false
                            onRefreshTree()
                        } else {
                            statusMessage = "Failed to create folder: ${result.exceptionOrNull()?.message}"
                        }
                    } catch (e: Exception) {
                        statusMessage = "Error: ${e.message}"
                    }
                }
            },
            onDismiss = { showFolderDialog = false },
        )
    }
}
