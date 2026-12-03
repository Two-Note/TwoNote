package org.twonote.plugins.filetree

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.twonote.api.LocalAppKernel
import org.twonote.api.extensions.createDirectory
import org.twonote.api.extensions.deleteFile
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.CreateDocumentRequest
import org.twonote.api.models.EditorOpenRequest
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize

/**
 * A single row in the file tree with expand/collapse, open, rename, delete,
 * and context-menu actions.
 *
 * Indentation is determined by [depth]. [expandedPaths] is mutated in-place to
 * track expanded directories across recompositions.
 *
 * @param node The node to render.
 * @param depth Indentation level (0 = root children).
 * @param expandedPaths Mutable list of currently expanded directory paths.
 * @param availableLayers Editor layer IDs used when creating files in a subdirectory.
 * @param onRefreshTree Invoked after any mutation to reload the tree.
 */
@Composable
fun FileTreeNodeView(
    node: FileNode,
    depth: Int,
    expandedPaths: MutableList<String>,
    availableLayers: List<String>?,
    onRefreshTree: () -> Unit
) {
    val kernel = LocalAppKernel.current
    val coroutineScope = rememberCoroutineScope()
    val translations = rememberPluginTranslations()

    val isExpanded = expandedPaths.contains(node.fullPath)
    val arrowRotation by animateFloatAsState(targetValue = if (isExpanded) 180f else 0f)

    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf(node.name) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newItemName by remember { mutableStateOf("") }
    var newItemStatus by remember { mutableStateOf("") }

    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    Column(modifier = Modifier.fillMaxWidth()) {
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        color = if (isHovered) MaterialTheme.colorScheme.surfaceVariant
                        else Color.Transparent,
                        shape = RoundedCornerShape(4.dp)
                    )
                    .hoverable(interactionSource = interactionSource)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                if (node.isDirectory) {
                                    if (expandedPaths.contains(node.fullPath)) {
                                        expandedPaths.remove(node.fullPath)
                                    } else {
                                        expandedPaths.add(node.fullPath)
                                    }
                                } else {
                                    coroutineScope.launch {
                                        kernel.sendRequest<Boolean>(
                                            targetNamespace = "org.twonote.editor",
                                            action = "open",
                                            payload = EditorOpenRequest(node.fullPath, displayName = node.name),
                                        )
                                    }
                                }
                            },
                            onLongPress = { showMenu = true }
                        )
                    }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.buttons.isSecondaryPressed) {
                                    showMenu = true
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.width((depth * 12).dp))

                if (node.isDirectory) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(arrowRotation),
                        contentAlignment = Alignment.Center
                    ) {
                        AppSvgIcon(name = "openFolder", size = IconSize.SMALL, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                } else {
                    Spacer(modifier = Modifier.width(24.dp))
                }

                Text(
                    text = node.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        color = if (node.isDirectory || node.name.endsWith(".md"))
                            MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                if (node.isDirectory) {
                    DropdownMenuItem(
                        text = { Text(translations[I18nKeys.newFile]) },
                        onClick = {
                            showMenu = false
                            newItemName = ""
                            newItemStatus = ""
                            showNewFileDialog = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(translations[I18nKeys.newFolder]) },
                        onClick = {
                            showMenu = false
                            newItemName = ""
                            newItemStatus = ""
                            showNewFolderDialog = true
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(translations[I18nKeys.rename]) },
                    onClick = {
                        showMenu = false
                        renameInput = node.name
                        showRenameDialog = true
                    }
                )
                DropdownMenuItem(
                    text = { Text(translations[I18nKeys.delete]) },
                    onClick = {
                        showMenu = false
                        coroutineScope.launch {
                            val result = kernel.deleteFile(path = node.fullPath, global = false)
                            result.onSuccess {
                                expandedPaths.remove(node.fullPath)
                                onRefreshTree()
                            }
                        }
                    }
                )
            }
        }

        if (showRenameDialog) {
            RenameDialog(
                node = node,
                initialName = renameInput,
                onDismiss = { showRenameDialog = false },
                onRenamed = { newName, newPath ->
                    showRenameDialog = false
                    if (expandedPaths.contains(node.fullPath)) {
                        expandedPaths.remove(node.fullPath)
                        expandedPaths.add(newPath)
                    }
                    onRefreshTree()
                },
            )
        }

        if (showNewFileDialog) {
            NewItemDialog(
                title = "New File in \"${node.name}\"",
                placeholder = "Filename",
                input = newItemName,
                onInputChange = { newItemName = it },
                status = newItemStatus,
                isDirectory = false,
                onCreate = {
                    val trimmed = newItemName.trim()
                    if (trimmed.isBlank()) return@NewItemDialog
                    showNewFileDialog = false
                    val parentPath = node.fullPath
                    val finalName = if (trimmed.endsWith(".md")) trimmed else "$trimmed.md"
                    val filePath = if (parentPath == ".") finalName else "$parentPath/$finalName"
                    val layerIds = availableLayers
                    if (layerIds.isNullOrEmpty()) {
                        newItemStatus = "No layers available"
                        return@NewItemDialog
                    }
                    coroutineScope.launch {
                        try {
                            val result = kernel.sendRequest<Boolean>(
                                targetNamespace = "org.twonote.editor",
                                action = "createDocument",
                                payload = CreateDocumentRequest(
                                    filePath = filePath,
                                    layers = layerIds,
                                ),
                            )
                            if (result.getOrNull() == true) {
                                if (!expandedPaths.contains(parentPath)) {
                                    expandedPaths.add(parentPath)
                                }
                                onRefreshTree()
                            } else {
                                newItemStatus = "Failed to create file."
                            }
                        } catch (e: Exception) {
                            newItemStatus = "Error: ${e.message}"
                        }
                    }
                },
                onDismiss = { showNewFileDialog = false },
            )
        }

        if (showNewFolderDialog) {
            NewItemDialog(
                title = "New Folder in \"${node.name}\"",
                placeholder = "Folder name",
                input = newItemName,
                onInputChange = { newItemName = it },
                status = newItemStatus,
                isDirectory = true,
                onCreate = {
                    val trimmed = newItemName.trim()
                    if (trimmed.isBlank()) return@NewItemDialog
                    showNewFolderDialog = false
                    val parentPath = node.fullPath
                    val directory = if (parentPath == ".") trimmed else "$parentPath/$trimmed"
                    coroutineScope.launch {
                        try {
                            val result = kernel.createDirectory(directory = directory)
                            if (result.isSuccess) {
                                if (!expandedPaths.contains(parentPath)) {
                                    expandedPaths.add(parentPath)
                                }
                                onRefreshTree()
                            } else {
                                newItemStatus = "Failed to create folder: ${result.exceptionOrNull()?.message}"
                            }
                        } catch (e: Exception) {
                            newItemStatus = "Error: ${e.message}"
                        }
                    }
                },
                onDismiss = { showNewFolderDialog = false },
            )
        }

        if (node.isDirectory && isExpanded) {
            val lineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawWithContent {
                        drawContent()
                        val startX = (depth * 12 + 10).dp.toPx()
                        drawLine(color = lineColor, start = Offset(startX, 0f), end = Offset(startX, size.height), strokeWidth = 1.dp.toPx())
                    }
            ) {
                node.children.forEach { child ->
                    FileTreeNodeView(
                        node = child,
                        depth = depth + 1,
                        expandedPaths = expandedPaths,
                        availableLayers = availableLayers,
                        onRefreshTree = onRefreshTree,
                    )
                }
            }
        }
    }
}
