package org.twonote.plugins.editor

import org.twonote.plugins.editor.models.LayoutAnchor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EditorViewportAndAnchorsTest {

    @Test
    fun setPanAndZoomClampsBounds() {
        val session = EditorSession(filePath = "notes/test.md")

        session.setPanAndZoom(panX = -500f, zoom = 0.1f)
        assertEquals(-200f, session.panOffsetX.value)
        assertEquals(0.4f, session.zoomScale.value)

        session.setPanAndZoom(panX = 5000f, zoom = 10f)
        assertEquals(3000f, session.panOffsetX.value)
        assertEquals(3.0f, session.zoomScale.value)

        session.setPanAndZoom(panX = 120f, zoom = 1.5f)
        assertEquals(120f, session.panOffsetX.value)
        assertEquals(1.5f, session.zoomScale.value)
    }

    @Test
    fun setLayerAnchorsMergesAndClearsPerLayer() {
        val session = EditorSession(filePath = "notes/test.md")

        val mdAnchors = mapOf(
            "b0" to LayoutAnchor(id = "b0", topYDp = 16f, heightDp = 30f, index = 0),
            "b1" to LayoutAnchor(id = "b1", topYDp = 46f, heightDp = 24f, index = 1),
        )
        val pdfAnchors = mapOf(
            "pdf:page-0" to LayoutAnchor(id = "pdf:page-0", topYDp = 0f, heightDp = 1100f, index = 0, isFixedPage = true),
        )

        session.setLayerAnchors("org.twonote.markdown:markdown", mdAnchors)
        session.setLayerAnchors("org.twonote.background:background", pdfAnchors)

        assertEquals(3, session.anchors.value.size)
        assertTrue(session.anchors.value["pdf:page-0"]?.isFixedPage == true)
        assertEquals(46f, session.anchors.value["b1"]?.topYDp)

        // Switching away from PDF clears only background anchors
        session.setLayerAnchors("org.twonote.background:background", emptyMap())
        assertEquals(2, session.anchors.value.size)
        assertFalse(session.anchors.value.containsKey("pdf:page-0"))
        assertTrue(session.anchors.value.containsKey("b0"))
    }

    @Test
    fun zoomAroundPointKeepsFocalDocumentPointStationary() {
        val session = EditorSession(filePath = "notes/test.md")
        session.viewportWidth.value = 1000
        session.viewportHeight.value = 1000
        session.contentHeight.value = 5000

        // Zoom 2x around screen focal point (300, 400) at density 2f
        session.zoomAroundPoint(
            targetZoom = 2.0f,
            focalXPx = 300f,
            focalYPx = 400f,
            density = 2f,
        )

        assertEquals(2.0f, session.zoomScale.value)
        // docX before zoom was 300 / (2 * 1) = 150dp.
        // After zoom=2x, panOffsetX should be 150 - 300 / (2 * 2) = 75dp.
        assertEquals(75f, session.panOffsetX.value)
        // docYUnscaled before zoom was 400 / 1 = 400px.
        // After zoom=2x, scrollOffset should be 400 * 2 - 400 = 400px.
        assertEquals(400, session.scrollOffset.value)
    }
}
