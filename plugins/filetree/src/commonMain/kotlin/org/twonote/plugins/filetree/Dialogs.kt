package org.twonote.plugins.filetree

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.twonote.api.LocalAppKernel
import org.twonote.api.extensions.addWorkspace
import org.twonote.api.extensions.removeWorkspace
import org.twonote.api.extensions.renameFile
import org.twonote.api.models.Workspace
import org.twonote.components.ButtonType
import org.twonote.components.TwoNoteButton

/**
 * Dialog for adding a new workspace with name, path, and a native Browse button (desktop).
 *
 * @param onDismiss Invoked when the dialog is dismissed without saving.
 * @param onAdded Invoked after the workspace is successfully registered.
 */
@Composable
fun AddWorkspaceDialog(
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
) {
    val kernel = LocalAppKernel.current
    val scope = rememberCoroutineScope()
    var newName by remember { mutableStateOf("") }
    var newPath by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Workspace") },
        text = {
            Column {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Workspace Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newPath,
                        onValueChange = { newPath = it },
                        label = { Text("Workspace Path") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    if (isDesktop()) {
                        Spacer(Modifier.width(8.dp))
                        TwoNoteButton(
                            text = "Browse",
                            onClick = {
                                scope.launch {
                                    val dir = pickDirectory()
                                    if (dir != null) newPath = dir
                                }
                            },
                            type = ButtonType.SECONDARY
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "The workspace does not create a folder automatically. Select or create the folder manually before adding.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (errorMsg != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = errorMsg!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TwoNoteButton(
                text = "Add",
                onClick = {
                    val name = newName.trim()
                    val path = newPath.trim()
                    if (name.isBlank() || path.isBlank()) {
                        errorMsg = "Both fields are required"
                        return@TwoNoteButton
                    }
                    scope.launch {
                        kernel.addWorkspace(Workspace(name, path))
                            .onSuccess {
                                onAdded()
                            }
                            .onFailure { errorMsg = it.message }
                    }
                }
            )
        },
        dismissButton = {
            TwoNoteButton(
                text = "Cancel",
                onClick = onDismiss,
                type = ButtonType.SECONDARY
            )
        }
    )
}

/** Confirmation dialog for removing a workspace from the list. */
@Composable
fun DeleteWorkspaceDialog(
    workspace: Workspace,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    val kernel = LocalAppKernel.current
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Workspace") },
        text = { Text("Delete \"${workspace.name}\"? This will remove it from the workspace list.") },
        confirmButton = {
            TwoNoteButton(text = "Delete", onClick = {
                scope.launch {
                    kernel.removeWorkspace(workspace.path)
                        .onSuccess { onDeleted() }
                }
            })
        },
        dismissButton = {
            TwoNoteButton(text = "Cancel", onClick = onDismiss, type = ButtonType.SECONDARY)
        }
    )
}

/**
 * Dialog to rename a file or directory via the kernel.
 *
 * Automatically appends `.md` for files whose new name lacks an extension.
 *
 * @param node The node being renamed.
 * @param initialName Pre-filled current name.
 * @param onDismiss Invoked when the dialog is dismissed.
 * @param onRenamed Invoked with the new name and computed full path after a successful rename.
 */
@Composable
fun RenameDialog(
    node: FileNode,
    initialName: String,
    onDismiss: () -> Unit,
    onRenamed: (newName: String, newPath: String) -> Unit,
) {
    val kernel = LocalAppKernel.current
    val coroutineScope = rememberCoroutineScope()
    var input by remember { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = if (node.isDirectory) "Rename folder" else "Rename file") },
        text = {
            Column {
                Text(text = "Enter new name:", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TwoNoteButton(
                text = "Save",
                onClick = {
                    val finalName = if (!node.isDirectory && !input.endsWith(".md")) "$input.md" else input
                    val basePath = node.fullPath.substringBeforeLast("/", missingDelimiterValue = "")
                    val newPath = if (basePath.isEmpty()) finalName else "$basePath/$finalName"

                    coroutineScope.launch {
                        val result = kernel.renameFile(from = node.fullPath, to = newPath, global = false)
                        result.onSuccess {
                            onRenamed(finalName, newPath)
                        }
                    }
                    onDismiss()
                }
            )
        },
        dismissButton = {
            TwoNoteButton(text = "Cancel", onClick = onDismiss, type = ButtonType.SECONDARY)
        }
    )
}

/**
 * Generic dialog for creating a new file or folder.
 *
 * Contains a text field with the given [placeholder], an error [status] line,
 * and Create/Cancel buttons. Use [isDirectory] to control label logic in the
 * caller (not consumed here).
 *
 * @param title Dialog title.
 * @param placeholder Text field placeholder.
 * @param input Current text field value.
 * @param onInputChange Text field change callback.
 * @param status Error or status message displayed below the text field.
 * @param isDirectory True when creating a directory (affects caller logic only).
 * @param onCreate Invoked when the Create button is pressed or ImeAction.Done is triggered.
 * @param onDismiss Invoked when the dialog is dismissed.
 */
@Composable
fun NewItemDialog(
    title: String,
    placeholder: String,
    input: String,
    onInputChange: (String) -> Unit,
    status: String,
    isDirectory: Boolean,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                TextField(
                    value = input,
                    onValueChange = onInputChange,
                    placeholder = { Text(placeholder) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onCreate() }),
                    modifier = Modifier.fillMaxWidth()
                )
                if (status.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TwoNoteButton(text = "Create", onClick = onCreate)
        },
        dismissButton = {
            TwoNoteButton(text = "Cancel", onClick = onDismiss, type = ButtonType.SECONDARY)
        }
    )
}
