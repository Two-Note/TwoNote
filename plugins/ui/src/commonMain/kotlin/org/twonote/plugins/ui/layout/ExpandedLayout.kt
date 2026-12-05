package org.twonote.plugins.ui.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.twonote.api.PluginUIFactory
import org.twonote.api.UIContext
import org.twonote.api.i18n.LocalizedString
import org.twonote.components.ToolbarButton
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
import org.twonote.plugins.ui.ActiveUIComponent
import org.twonote.plugins.ui.I18nKeys
import org.twonote.plugins.ui.rememberPluginTranslations
import org.twonote.plugins.ui.UIManager
import org.twonote.plugins.ui.resizeCursor

private const val SIDEBAR_MIN_WIDTH = 150f
private const val SIDEBAR_MAX_WIDTH = 600f
private const val SIDEBAR_COLLAPSE_THRESHOLD = 100f
private const val HANDLE_WIDTH_DP = 4
private val TAB_MAX_WIDTH = 200.dp
private val TAB_MIN_WIDTH = 80.dp

private enum class SidebarSide { LEFT, RIGHT }

/** Resolves the display title for a UI component, preferring its localized `"title"` payload. */
@Composable
internal fun ActiveUIComponent.resolveTitle(): String? =
    when (val raw = context.payload["title"] ?: context.payload["fileName"] ?: context.payload["pluginName"]) {
        is LocalizedString -> raw.resolve()
        is String -> raw
        else -> null
    }

/**
 * Sidebar panel with a draggable [DragHandle] on its inner edge for resizing.
 *
 * Collapses automatically via [onWidthChange] when the caller detects the width drops below the
 * collapse threshold. The handle is placed on the right edge for [SidebarSide.LEFT] and on the
 * left edge for [SidebarSide.RIGHT].
 *
 * @param component Content rendered inside the sidebar.
 * @param side Which side of the layout this sidebar occupies; determines handle placement.
 * @param widthDp Current sidebar width in dp, stored as [Float] for delta arithmetic.
 * @param onWidthChange Invoked with the horizontal drag delta in px; caller is responsible for
 *   clamping and collapse logic.
 */
@Composable
private fun ResizableSidebar(
    component: ActiveUIComponent,
    side: SidebarSide,
    widthDp: Float,
    onWidthChange: (Float) -> Unit,
) {
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Row(modifier = Modifier.width(widthDp.dp).fillMaxHeight()) {
        if (side == SidebarSide.RIGHT) {
            DragHandle(side, borderColor, showBorder = true, onWidthChange)
        }

        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            component.factory.Render(component.context)
        }

        if (side == SidebarSide.LEFT) {
            DragHandle(side, borderColor, showBorder = false, onWidthChange)
        }
    }
}

/**
 * Invisible 4dp-wide hit area used to resize a [ResizableSidebar].
 *
 * Shows a 1dp border line via [drawBehind] when [showBorder] is true (right sidebar).
 * Drag direction is inverted for [SidebarSide.RIGHT] so the delta always represents
 * a positive increase in sidebar width when dragged outward.
 *
 * @param side Determines drag-delta sign and cursor orientation.
 * @param borderColor Color of the optional border line.
 * @param showBorder Whether to draw the 1dp divider line.
 * @param onWidthChange Invoked with the signed drag delta in dp on each drag event.
 */
@Composable
private fun DragHandle(
    side: SidebarSide,
    borderColor: Color,
    showBorder: Boolean,
    onWidthChange: (Float) -> Unit,
) {
    Box(
        modifier = Modifier
            .width(HANDLE_WIDTH_DP.dp)
            .fillMaxHeight()
            .then(
                other = if (showBorder) {
                    Modifier.drawBehind {
                        drawLine(
                            color = borderColor,
                            start = Offset(x = size.width / 2f, y = 0f),
                            end = Offset(x = size.width / 2f, y = size.height),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                } else {
                    Modifier
                }
            )
            .pointerHoverIcon(resizeCursor())
            .pointerInput(key1 = side) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val delta = if (side == SidebarSide.LEFT) dragAmount.x else -dragAmount.x
                    onWidthChange(delta)
                }
            }
    )
}

/**
 * Scrollable tab strip for [UIManager.centerTabs].
 *
 * Tab widths are computed from available space so they never push the new-tab (+) button or
 * right-sidebar toggle off-screen. The active tab is indicated by a [TabRowDefaults.SecondaryIndicator].
 * Inactive tabs show a subtle hover highlight. Closing a tab activates the nearest remaining tab.
 */
@Composable
private fun TabBar(uiManager: UIManager) {
    val tabs = uiManager.centerTabs
    if (tabs.isEmpty()) return
    val activeTabId = uiManager.activeTabId
    val selectedIndex = tabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(minimumValue = 0)

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        val tabCount = tabs.size.coerceAtLeast(minimumValue = 1)
        // Reserve space for the + button and sidebar toggle (each 36.dp)
        val tabAreaWidth = maxWidth - 36.dp * 2
        val tabWidth: Dp = (tabAreaWidth / tabCount).coerceIn(TAB_MIN_WIDTH, TAB_MAX_WIDTH)
        // Never exceed tabAreaWidth so the + and sidebar buttons are never pushed off-screen
        val tabRowWidth = (tabWidth * tabCount).coerceAtMost(maximumValue = tabAreaWidth)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SecondaryScrollableTabRow(
                selectedTabIndex = selectedIndex,
                modifier = Modifier.width(tabRowWidth),
                scrollState = rememberScrollState(),
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.primary,
                edgePadding = 1.dp,
                divider = {},
                indicator = {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(selectedIndex),
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
            ) {
                tabs.forEachIndexed { index, tab ->
                    val isActive = index == selectedIndex
                    val interactionSource = remember { MutableInteractionSource() }
                    val isHovered by interactionSource.collectIsHoveredAsState()

                    Tab(
                        selected = isActive,
                        onClick = { uiManager.activeTabId = tab.id },
                        modifier = Modifier
                            .widthIn(min = 80.dp, max = tabWidth)
                            .hoverable(interactionSource)
                            .background(
                                color = if (isHovered && !isActive) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                                } else {
                                    Color.Transparent
                                }
                            ),
                        selectedContentColor = MaterialTheme.colorScheme.onSurface,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        interactionSource = interactionSource,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val titleText = tab.resolveTitle() ?: tab.id
                            Text(
                                text = titleText,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            IconButton(
                                onClick = {
                                    uiManager.closeTab(tab.id)
                                },
                                shape = RoundedCornerShape(percent = 20),
                                modifier = Modifier.size(18.dp),
                                colors = IconButtonDefaults.iconButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    containerColor = Color.Transparent,
                                ),
                            ) {
                                AppSvgIcon(
                                    name = "abort",
                                    size = IconSize.TINY,
                                    tint = if (isActive)
                                        MaterialTheme.colorScheme.onSurface
                                    else
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Flexible space separates the tab group from the sidebar toggle
            Spacer(modifier = Modifier.weight(1f))

            // Right sidebar toggle — pinned to the far right
            IconButton(
                onClick = { uiManager.rightSidebarCollapsed = !uiManager.rightSidebarCollapsed },
                shape = RoundedCornerShape(percent = 20),
                modifier = Modifier.size(36.dp),
            ) {
                val iconName = if (uiManager.rightSidebarCollapsed) "panelRightOpen" else "panelRightClose"
                AppSvgIcon(
                    name = iconName,
                    size = IconSize.LARGE_DESKTOP,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/**
 * Full expanded/medium layout: `[ Left Sidebar | Toolbar | Center (tabs + content) | Right Sidebar ]`
 *
 * Both sidebars are resizable and collapsible. The toolbar is a fixed 48dp column containing
 * the left-sidebar toggle, [UIManager.toolbarTop] items, and [UIManager.toolbarBottom] items
 * pinned to the bottom. The center column hosts [TabBar] above the active tab's content.
 *
 * @param uiManager Shared UI state driving sidebar visibility, tab selection, and toolbar items.
 */
@Composable
fun ExpandedLayout(uiManager: UIManager) {
    val translations = rememberPluginTranslations()

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        // --- TAB BAR ---

        Row(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
        ) {
            // --- LEFT SIDEBAR ---
            if (!uiManager.leftSidebarCollapsed) {
                uiManager.leftSidebar?.let { component ->
                    ResizableSidebar(
                        component = component,
                        side = SidebarSide.LEFT,
                        widthDp = uiManager.leftSidebarWidth,
                        onWidthChange = { delta ->
                            val newWidth = uiManager.leftSidebarWidth + delta
                            if (newWidth < SIDEBAR_COLLAPSE_THRESHOLD) {
                                uiManager.leftSidebarCollapsed = true
                            } else {
                                uiManager.leftSidebarWidth = newWidth.coerceIn(SIDEBAR_MIN_WIDTH, SIDEBAR_MAX_WIDTH)
                            }
                        }
                    )
                }
            }

            // --- TOOLBAR ---
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(48.dp)
                    .background(color = MaterialTheme.colorScheme.surfaceVariant)
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val iconName = if (uiManager.leftSidebarCollapsed) "panelLeftOpen" else "panelLeftClose"
                val sidebarTooltip = if (uiManager.leftSidebarCollapsed) translations[I18nKeys.openSidebar] else translations[I18nKeys.closeSidebar]
                ToolbarButton(
                    onClick = { uiManager.leftSidebarCollapsed = !uiManager.leftSidebarCollapsed },
                    iconName = iconName,
                    tooltip = sidebarTooltip,
                    iconTint = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(16.dp))
                uiManager.activeToolbarTop.value.forEach { it.factory.Render(it.context) }
                Spacer(modifier = Modifier.weight(1f))
                uiManager.toolbarBottom.reversed().forEach { it.factory.Render(it.context) }
            }

            // --- CENTER ---
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                TabBar(uiManager)
                Box(modifier = Modifier.fillMaxSize().padding(all = 8.dp)) {
                    val activeTab = uiManager.getActiveCenterTab()
                    if (activeTab != null) {
                        androidx.compose.runtime.key(activeTab.id) {
                            if (activeTab.id == "twonote-plugin-store-tab") {
                                activeTab.factory.Render(activeTab.context)
                            } else {
                                SelectionContainer {
                                    activeTab.factory.Render(activeTab.context)
                                }
                            }
                        }
                    } else {
                        Text(translations[I18nKeys.noOpenFiles], modifier = Modifier.align(Alignment.Center))
                    }
                }
            }

            // --- RIGHT SIDEBAR ---
            if (!uiManager.rightSidebarCollapsed) {
                if (uiManager.rightSidebar != null) {
                    uiManager.rightSidebar?.let { component ->
                        ResizableSidebar(
                            component = component,
                            side = SidebarSide.RIGHT,
                            widthDp = uiManager.rightSidebarWidth,
                            onWidthChange = { delta ->
                                val newWidth = uiManager.rightSidebarWidth + delta
                                if (newWidth < SIDEBAR_COLLAPSE_THRESHOLD) {
                                    uiManager.rightSidebarCollapsed = true
                                } else {
                                    uiManager.rightSidebarWidth = newWidth.coerceIn(SIDEBAR_MIN_WIDTH, SIDEBAR_MAX_WIDTH)
                                }
                            }
                        )
                    }
                } else {
                    // Empty sidebar with ResizableSidebar wrapper (includes handle and border)
                    ResizableSidebar(
                        component = ActiveUIComponent(
                            id = "placeholder-right-sidebar",
                            factory = PluginUIFactory {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    // Header
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = translations[I18nKeys.noContent],
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }

                                    // Divider line
                                    androidx.compose.material3.Divider(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp),
                                        color = MaterialTheme.colorScheme.outline
                                    )

                                    // Empty content
                                    Box(modifier = Modifier.fillMaxSize())
                                }
                            },
                            context = UIContext(emptyMap())
                        ),
                        side = SidebarSide.RIGHT,
                        widthDp = uiManager.rightSidebarWidth,
                        onWidthChange = { delta ->
                            val newWidth = uiManager.rightSidebarWidth + delta
                            if (newWidth < SIDEBAR_COLLAPSE_THRESHOLD) {
                                uiManager.rightSidebarCollapsed = true
                            } else {
                                uiManager.rightSidebarWidth = newWidth.coerceIn(SIDEBAR_MIN_WIDTH, SIDEBAR_MAX_WIDTH)
                            }
                        }
                    )
                }
            }
        }
    }
}
