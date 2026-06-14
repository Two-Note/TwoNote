package org.twonote.plugins.ui

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.UIContext
import org.twonote.plugins.ui.theme.AppTheme
import org.twonote.plugins.ui.theme.Contrast

/**
 * Active UI component wrapper associating an [id], rendering [factory], and [context].
 *
 * Used by [UIManager] to track registered components in various layout slots.
 *
 * @property id Unique identifier for this component instance.
 * @property factory Composable factory that renders the component.
 * @property context Contextual data passed to the component (e.g., `fileName`, `title`).
 */
data class ActiveUIComponent(
    val id: String,
    val factory: PluginUIFactory,
    val context: UIContext
)

/**
 * Central state manager for TwoNote's adaptive UI layout system.
 *
 * Manages all layout slots (sidebars, toolbars, center tabs, popups), their visibility,
 * dimensions, and theme configuration. Layouts ([CompactLayout], [LandscapeCompactLayout],
 * [ExpandedLayout]) observe these properties to render content responsively.
 *
 * All mutable properties use Compose state primitives ([mutableStateOf], [mutableStateListOf])
 * to trigger recomposition when changed.
 */
class UIManager(private val kernel: TwoNoteKernel) {
    /** Current window size class; set by [RootLayout] based on measured dimensions. */
    var windowSize by mutableStateOf(WindowSize.EXPANDED)

    // --- Sidebar slots ---

    /** Left sidebar content component; `null` if no plugin has registered content. */
    var leftSidebar by mutableStateOf<ActiveUIComponent?>(null)

    /** Right sidebar content component; `null` if no plugin has registered content. */
    var rightSidebar by mutableStateOf<ActiveUIComponent?>(null)

    /** Active popup/dialog overlay; rendered as [ModalBottomSheet] (compact) or [BasicAlertDialog] (expanded). */
    private val _popupStack = mutableStateListOf<ActiveUIComponent>()
    var popup: ActiveUIComponent?
        get() = _popupStack.lastOrNull()
        set(value) {
            if (value == null) {
                // If something sets uiManager.popup = null, clear the top popup
                closeCurrentPopup()
            } else {
                // If something assigns a component directly, push it to the stack
                openPopup(value)
            }
        }

    /** Left sidebar width in dp; persists across collapse/expand cycles. */
    var leftSidebarWidth by mutableStateOf(250f)

    /** Right sidebar width in dp; persists across collapse/expand cycles. */
    var rightSidebarWidth by mutableStateOf(250f)

    /** Whether the left sidebar is hidden; toggled via toolbar button. */
    var leftSidebarCollapsed by mutableStateOf(false)

    /** Whether the right sidebar is hidden; defaults to collapsed. */
    var rightSidebarCollapsed by mutableStateOf(true)

    // --- Toolbar slots ---

    /** Vertical toolbar top section components; rendered below the left-sidebar toggle in [ExpandedLayout]. */
    val toolbarTop = mutableStateListOf<ActiveUIComponent>()

    /**
     * Cached subset of [toolbarTop] filtered to only show items for the currently active tab.
     *
     * Global toolbar items (those without a `tabId` in their context payload) are always included.
     * Per-tab items are included only when their `tabId` matches [activeTabId].
     *
     * Uses [derivedStateOf] to avoid allocating a new list on every frame — recalculation only
     * triggers when [toolbarTop] or [activeTabId] changes.
     */
    val activeToolbarTop: State<List<ActiveUIComponent>> = derivedStateOf {
        val active = activeTabId
        toolbarTop.filter { item ->
            val itemTabId = item.context.payload["tabId"] as? String
            itemTabId == null || itemTabId == active
        }
    }

    /** Vertical toolbar bottom section components; rendered in **reverse** order, pinned to bottom. */
    val toolbarBottom = mutableStateListOf<ActiveUIComponent>()

    // --- Compact top bar slots ---

    /** Left action slot in [CompactLayout] top bar; typically navigation actions. */
    val compactTopBarLeft = mutableStateListOf<ActiveUIComponent>()

    /** Right action slot in [CompactLayout] top bar; typically contextual actions. */
    val compactTopBarRight = mutableStateListOf<ActiveUIComponent>()

    // --- Center tabs ---

    /** All center content tabs; each tab represents a document or view. */
    val centerTabs = mutableStateListOf<ActiveUIComponent>()

    /** ID of the currently active center tab; `null` when no tabs are open. */
    var activeTabId by mutableStateOf<String?>(null)

    /** Display name of the active file/document; shown in top bars across layouts. */
    var activeFileName by mutableStateOf<String?>(null)

    // --- Theme ---

    /** Active color scheme; see [AppTheme] for available themes. */
    var appTheme by mutableStateOf(AppTheme.DHBW)

    /** Dark mode override; `null` follows system preference, `true`/`false` forces light/dark. */
    var darkTheme by mutableStateOf<Boolean?>(null)

    /** Contrast level for accessibility; see [Contrast]. */
    var contrast by mutableStateOf(Contrast.STANDARD)

    /**
     * Returns the active center tab component, or `null` if [activeTabId] is unset or not found.
     *
     * @return The [ActiveUIComponent] matching [activeTabId], or `null`.
     */
    fun getActiveCenterTab(): ActiveUIComponent? =
        centerTabs.find { it.id == activeTabId }

    /**
     * Removes a tab and cleans up associated toolbar items.
     *
     * Called by layout composables when the user closes a tab. Removes the tab from
     * [centerTabs] and purges any [toolbarTop] items whose payload contains a
     * `tabId` matching the closed tab. Expects subscribers to the
     * `org.twonote.ui.tab.closed` event to handle any additional per-plugin cleanup.
     *
     * @param tabId The id of the tab to remove.
     */
    fun closeTab(tabId: String) {
        val idx = centerTabs.indexOfFirst { it.id == tabId }
        if (idx == -1) return

        centerTabs.removeAt(idx)
        toolbarTop.removeAll { it.context.payload["tabId"] == tabId }

        if (tabId == activeTabId) {
            activeTabId = centerTabs.getOrNull(
                (idx - 1).coerceAtLeast(0)
            )?.id
        }

        kernel.publishEvent(
            "org.twonote.ui.tab.closed", tabId
        )
    }

    /** Push a new popup onto the stack */
    fun openPopup(component: ActiveUIComponent) {
        _popupStack.add(component)
    }

    /** Pop only the top-most popup off the stack */
    fun closeCurrentPopup() {
        if (_popupStack.isNotEmpty()) {
            _popupStack.removeLast()
        }
    }
}
