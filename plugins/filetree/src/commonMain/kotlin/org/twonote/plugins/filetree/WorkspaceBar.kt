package org.twonote.plugins.filetree

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.twonote.api.LocalAppKernel
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.addWorkspace
import org.twonote.api.extensions.getWorkspaces
import org.twonote.api.extensions.removeWorkspace
import org.twonote.api.extensions.sendRequest
import org.twonote.api.extensions.setCurrentWorkspace
import org.twonote.api.models.FileEvent
import org.twonote.api.models.Workspace
import org.twonote.components.ButtonType
import org.twonote.components.TwoNoteButton
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize

/**
 * Workspace switcher bar with a dropdown to switch, add, or delete workspaces.
 *
 * Only rendered on desktop platforms ([isDesktop] must be true).
 */
@Composable
fun WorkspaceBar() {
    val kernel = LocalAppKernel.current
    val scope = rememberCoroutineScope()
    val translations = rememberPluginTranslations()
    var expanded by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var workspaceToDelete by remember { mutableStateOf<Workspace?>(null) }
    val arrowRotation by animateFloatAsState(targetValue = if (expanded) 180f else 0f)

    var refreshTrigger by remember { mutableStateOf(0) }

    DisposableEffect(Unit) {
        val subscription = kernel.subscribe<FileEvent>("file_changed") {
            refreshTrigger++
        }
        onDispose { subscription.cancel() }
    }

    val allWorkspaces by produceState<List<Workspace>>(initialValue = emptyList(), key1 = refreshTrigger) {
        value = kernel.getWorkspaces().getOrNull() ?: emptyList()
    }

    val currentRootPath by produceState<String?>(initialValue = null, key1 = refreshTrigger) {
        value = kernel.sendRequest<String>("org.twonote.io", "workspace.currentRoot", Unit).getOrNull()
    }

    val currentWorkspace = allWorkspaces.find { it.path == currentRootPath }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppSvgIcon(name = "logoRed", size = IconSize.LARGE_DESKTOP)
        Spacer(Modifier.width(12.dp))

        Box {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .rotate(arrowRotation)
                    .clickable { expanded = !expanded },
                contentAlignment = Alignment.Center
            ) {
                AppSvgIcon(
                    name = "openFolder",
                    size = IconSize.SMALL,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("+ ${translations[I18nKeys.addWorkspace]}") },
                    onClick = {
                        expanded = false
                        showAddDialog = true
                    }
                )
                HorizontalDivider()

                if (allWorkspaces.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text(translations[I18nKeys.noWorkspacesFound]) },
                        onClick = { },
                        enabled = false
                    )
                } else {
                    allWorkspaces.forEach { workspace ->
                        val isActive = workspace.path == currentRootPath
                        DropdownMenuItem(
                            leadingIcon = if (isActive) {
                                {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .background(
                                                color = MaterialTheme.colorScheme.primary,
                                                shape = CircleShape
                                            )
                                    )
                                }
                            } else null,
                            text = {
                                Text(
                                    text = workspace.name,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                )
                            },
                            trailingIcon = {
                                if (!isActive) {
                                    IconButton(onClick = {
                                        workspaceToDelete = workspace
                                        expanded = false
                                    }) {
                                        AppSvgIcon(
                                            name = "abort",
                                            size = IconSize.XS,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            },
                            onClick = {
                                expanded = false
                                if (!isActive) {
                                    scope.launch {
                                        kernel.setCurrentWorkspace(workspace.path)
                                            .onSuccess { refreshTrigger++ }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(6.dp))

        Text(
            text = currentWorkspace?.name ?: currentRootPath?.substringAfterLast("/") ?: translations[I18nKeys.noWorkspace],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold
            ),
            modifier = Modifier.weight(1f)
        )
    }

    if (showAddDialog) {
        AddWorkspaceDialog(
            onDismiss = { showAddDialog = false },
            onAdded = { showAddDialog = false; refreshTrigger++ },
        )
    }

    workspaceToDelete?.let { workspace ->
        DeleteWorkspaceDialog(
            workspace = workspace,
            onDismiss = { workspaceToDelete = null },
            onDeleted = { workspaceToDelete = null; refreshTrigger++ },
        )
    }
}
