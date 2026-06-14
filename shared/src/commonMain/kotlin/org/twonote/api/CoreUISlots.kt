package org.twonote.api

/**
 * Core UI slot identifiers for plugin content registration.
 *
 * Use these constants when registering UI components via `UIPlugin` to ensure consistency
 * and avoid hardcoded strings. Each constant maps to a specific region in the application layout.
 */
object CoreUISlots {
    /** Root application container; typically used for full-screen overlays. */
    const val ROOT = "root"

    /** Left sidebar panel in expanded layouts; collapsible via toggle button. */
    const val LEFT_SIDEBAR = "core:left-sidebar"

    /** Right sidebar panel in expanded layouts; collapsible via toggle button. */
    const val RIGHT_SIDEBAR = "core:right-sidebar"

    /** Main content area; supports multiple tabs in expanded layouts. */
    const val CENTER = "center"

    /** Popup/dialog overlay; rendered as `ModalBottomSheet` on compact or `BasicAlertDialog` on expanded. */
    const val POPUP = "core:popup"

    /** Top section of the vertical toolbar in expanded layouts. */
    const val TOOLBAR_TOP = "toolbarTop"

    /** Bottom section of the vertical toolbar in expanded layouts; rendered in reverse order. */
    const val TOOLBAR_BOTTOM = "toolbarBottom"

    /** Left action slot in the compact top bar (portrait phones). */
    const val COMPACT_TOP_BAR_LEFT = "compactTopBarLeft"

    /** Right action slot in the compact top bar (portrait phones). */
    const val COMPACT_TOP_BAR_RIGHT = "compactTopBarRight"
}
