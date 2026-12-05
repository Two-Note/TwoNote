package org.twonote.wasm

import org.twonote.kernel.kernelJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UIDescriptorTest {

    @Test
    fun `legacy minimal Button and Column JSON still deserializes`() {
        val raw = """
            {
              "type": "Column",
              "id": "col_0",
              "children": [
                { "type": "Button", "id": "btn_0", "label": "Go", "action_id": "c0::go" }
              ]
            }
        """.trimIndent()

        val node = kernelJson.decodeFromString<UIDescriptor>(raw)
        assertIs<UIDescriptor.Column>(node)
        assertNull(node.style)
        val btn = assertIs<UIDescriptor.Button>(node.children.single())
        assertEquals(ButtonVariant.FILLED, btn.variant)
        assertEquals("c0::go", btn.actionId)
    }

    @Test
    fun `NodeStyle and new containers deserialize properly`() {
        val raw = """
            {
              "type": "Tabs",
              "id": "tabs_0",
              "selected_index": 1,
              "action_id": "c0::tab",
              "style": {
                "fill_max_width": true,
                "padding_dp": 12,
                "background": "SURFACE_VARIANT",
                "corner_radius_dp": 8
              },
              "tabs": [
                {
                  "label": "First",
                  "content": { "type": "Badge", "id": "b_0", "text": "NEW" }
                },
                {
                  "label": "Second",
                  "icon": "settings",
                  "content": {
                    "type": "Grid",
                    "id": "g_0",
                    "columns": 3,
                    "children": [
                      { "type": "Progress", "id": "p_0", "value": 0.5, "variant": "CIRCULAR" },
                      { "type": "Banner", "id": "bn_0", "message": "Heads up", "severity": "WARNING" },
                      { "type": "CodeBlock", "id": "cb_0", "code": "fn main() {}", "language": "rust" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val node = kernelJson.decodeFromString<UIDescriptor>(raw)
        assertIs<UIDescriptor.Tabs>(node)
        assertEquals(1, node.selectedIndex)
        assertTrue(node.style?.fillMaxWidth == true)
        assertEquals(12, node.style?.paddingDp)
        assertEquals(ColorRole.SURFACE_VARIANT, node.style?.background)

        val grid = assertIs<UIDescriptor.Grid>(node.tabs[1].content)
        assertEquals(3, grid.columns)
        assertIs<UIDescriptor.Progress>(grid.children[0])
        assertIs<UIDescriptor.Banner>(grid.children[1])
        assertIs<UIDescriptor.CodeBlock>(grid.children[2])
    }

    @Test
    fun `interactive Canvas and new DrawCommands deserialize`() {
        val raw = """
            {
              "type": "Canvas",
              "id": "cv_0",
              "heightDp": 240,
              "on_tap_action_id": "c0::tap",
              "on_drag_action_id": "c0::drag",
              "commands": [
                { "type": "RoundRect", "x": 10, "y": 10, "width": 80, "height": 40, "radius_x": 6, "radius_y": 6 },
                { "type": "Arc", "x": 0, "y": 0, "width": 50, "height": 50, "start_angle": 0, "sweep_angle": 90, "use_center": true },
                { "type": "Path", "points": [{ "x": 0, "y": 0 }, { "x": 20, "y": 20 }], "closed": true },
                { "type": "Text", "text": "42%", "x": 15, "y": 25, "font_size_sp": 16 }
              ]
            }
        """.trimIndent()

        val node = kernelJson.decodeFromString<UIDescriptor>(raw)
        assertIs<UIDescriptor.Canvas>(node)
        assertEquals("c0::tap", node.onTapActionId)
        assertEquals("c0::drag", node.onDragActionId)
        assertEquals(4, node.commands.size)
        assertIs<DrawCommand.RoundRect>(node.commands[0])
        assertIs<DrawCommand.Arc>(node.commands[1])
        assertIs<DrawCommand.Path>(node.commands[2])
        assertIs<DrawCommand.Text>(node.commands[3])
    }
}
