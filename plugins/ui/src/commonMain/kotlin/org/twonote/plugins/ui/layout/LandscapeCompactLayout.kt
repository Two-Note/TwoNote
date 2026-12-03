package org.twonote.plugins.ui.layout

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import org.twonote.plugins.ui.I18nKeys
import org.twonote.plugins.ui.rememberPluginTranslations

/**
 * Center content area for [LandscapeCompactLayout], overlaying sidebar panels as full-screen
 * covers that slide in vertically — top for the left sidebar, bottom for the right sidebar.
 *
 * Extracted as a standalone composable to avoid ambiguous resolution of [AnimatedVisibility]
 * inside a [RowScope].
 *
 * @param uiManager Source of sidebar collapsed state and sidebar content components.
 * @param activeTab Tab whose content is rendered as the base layer.
 * @param modifier Applied to the root [Box]; pass [RowScope.weight] from the caller.
 */
@Composable
private fun CenterContentWithSidebars(
    uiManager: UIManager,
    activeTab: org.twonote.plugins.ui.ActiveUIComponent,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxHeight()) {
        SelectionContainer {
            activeTab.factory.Render(activeTab.context)
        }

        AnimatedVisibility(
            visible = !uiManager.leftSidebarCollapsed,
            enter = slideInVertically { -it },
            exit = slideOutVertically { -it },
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
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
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
}

/**
 * Phone landscape layout (width ≥ 600dp, height < 480dp):
 * `[ VerticalFloatingToolbar | Center content ]`
 *
 * Replaces [CompactLayout]'s bottom [BottomAppBar] with a [VerticalFloatingToolbar] pinned to
 * the left edge, rendering [UIManager.toolbarTop] at the top and [UIManager.toolbarBottom] at
 * the bottom of the toolbar column. Sidebars slide in vertically over the center content.
 *
 * Falls back to [UIManager.leftSidebar] full-screen when no center tab is active.
 *
 * @param uiManager Shared UI state.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LandscapeCompactLayout(uiManager: UIManager) {
    val activeTab = uiManager.getActiveCenterTab()
    val translations = rememberPluginTranslations()

    if (activeTab != null) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (uiManager.leftSidebarCollapsed && uiManager.rightSidebarCollapsed)
                                activeTab?.resolveTitle() ?: uiManager.activeFileName ?: translations[I18nKeys.untitled]
                            else
                                translations[I18nKeys.sidebar],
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
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .imePadding(),
                ) {
                    // --- VERTICAL FLOATING TOOLBAR ---
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        VerticalFloatingToolbar(
                            expanded = true,
                            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
                            contentPadding = PaddingValues(vertical = 8.dp),
                            modifier = Modifier.width(48.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                uiManager.activeToolbarTop.value.forEach { it.factory.Render(it.context) }
                                if (uiManager.toolbarBottom.isNotEmpty()) {
                                    Spacer(modifier = Modifier.weight(1f))
                                    uiManager.toolbarBottom.reversed()
                                        .forEach { it.factory.Render(it.context) }
                                }
                            }
                        }
                    }

                    // --- CENTER CONTENT ---
                    CenterContentWithSidebars(
                        uiManager = uiManager,
                        activeTab = activeTab,
                        modifier = Modifier.weight(1f),
                    )
                }
            },
        )
    } else {
        Box(modifier = Modifier.fillMaxSize().imePadding()) {
            val sidebar = uiManager.leftSidebar
            if (sidebar != null) {
                sidebar.factory.Render(sidebar.context)
            } else {
                Text(
                    text = translations[I18nKeys.noContent],
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}
