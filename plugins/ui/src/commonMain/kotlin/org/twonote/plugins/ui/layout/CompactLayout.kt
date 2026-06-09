package org.twonote.plugins.ui.layout

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
import org.twonote.plugins.ui.UIManager

/**
 * Portrait phone layout with two sub-states:
 *
 * - **No tab open**: [UIManager.leftSidebar] fills the screen (entry-point state).
 * - **Tab open**: [TopAppBar] + full-screen center content + [BottomAppBar] with
 *   [UIManager.toolbarTop] items centered horizontally. Left and right sidebars slide
 *   in horizontally over the content when expanded.
 *
 * The top bar title switches to "Sidebar" and hides sidebar-open actions while a sidebar
 * is visible, to prevent conflicting toggles.
 *
 * @param uiManager Shared UI state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompactLayout(uiManager: UIManager) {
    val activeTab = uiManager.getActiveCenterTab()

    if (activeTab != null) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (uiManager.leftSidebarCollapsed && uiManager.rightSidebarCollapsed)
                                uiManager.activeFileName ?: "Untitled"
                            else
                                "Sidebar",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (uiManager.leftSidebarCollapsed && uiManager.rightSidebarCollapsed) {
                            IconButton(onClick = { uiManager.leftSidebarCollapsed = false }) {
                                AppSvgIcon(
                                    name = "panelLeftOpen",
                                    size = IconSize.LARGE_MOBILE,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else if (!uiManager.leftSidebarCollapsed) {
                            IconButton(onClick = { uiManager.leftSidebarCollapsed = true }) {
                                AppSvgIcon(
                                    name = "panelLeftClose",
                                    size = IconSize.LARGE_MOBILE,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    },
                    actions = {
                        if (!uiManager.rightSidebarCollapsed) {
                            IconButton(onClick = { uiManager.rightSidebarCollapsed = true }) {
                                AppSvgIcon(
                                    name = "panelRightClose",
                                    size = IconSize.LARGE_MOBILE,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else if (uiManager.leftSidebarCollapsed) {
                            IconButton(onClick = { uiManager.rightSidebarCollapsed = false }) {
                                AppSvgIcon(
                                    name = "panelRightOpen",
                                    size = IconSize.LARGE_MOBILE,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                )
            },
            content = { paddingValues ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .imePadding()
                ) {
                    SelectionContainer {
                        activeTab.factory.Render(activeTab.context)
                    }

                    AnimatedVisibility(
                        visible = !uiManager.leftSidebarCollapsed,
                        enter = slideInHorizontally { -it },
                        exit = slideOutHorizontally { -it },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surface)
                        ) {
                            uiManager.leftSidebar?.let { component ->
                                SelectionContainer {
                                    component.factory.Render(component.context)
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = !uiManager.rightSidebarCollapsed,
                        enter = slideInHorizontally { it },
                        exit = slideOutHorizontally { it },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surface)
                        ) {
                            uiManager.rightSidebar?.let { component ->
                                SelectionContainer {
                                    component.factory.Render(component.context)
                                }
                            }
                        }
                    }
                }
            },
            bottomBar = {
                BottomAppBar {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (uiManager.leftSidebarCollapsed) {
                            uiManager.activeToolbarTop.value.forEach { component ->
                                component.factory.Render(component.context)
                            }
                        }
                        else {
                            uiManager.toolbarBottom.forEach { component ->
                                component.factory.Render(component.context)
                            }
                        }
                    }
                }
            }
        )
    } else {
        Box(modifier = Modifier.fillMaxSize().imePadding()) {
            val sidebar = uiManager.leftSidebar
            if (sidebar != null) {
                SelectionContainer {
                    sidebar.factory.Render(sidebar.context)
                }
            } else {
                Text(
                    text = "No content",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}
