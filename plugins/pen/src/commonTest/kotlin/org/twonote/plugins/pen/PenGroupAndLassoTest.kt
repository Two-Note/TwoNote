package org.twonote.plugins.pen

import androidx.compose.ui.geometry.Offset
import kotlinx.serialization.json.Json
import org.twonote.plugins.editor.models.LayoutAnchor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PenGroupAndLassoTest {

    private val textAnchors = mapOf(
        "b0" to LayoutAnchor("b0", topYDp = 16f, heightDp = 30f, index = 0),
        "b1" to LayoutAnchor("b1", topYDp = 60f, heightDp = 24f, index = 1),
        "b2" to LayoutAnchor("b2", topYDp = 120f, heightDp = 24f, index = 2),
    )

    @Test
    fun resolveBestAnchorPrioritizesFixedPagePdfAnchors() {
        val mixed = textAnchors + mapOf(
            "pdf:page-0" to LayoutAnchor("pdf:page-0", topYDp = 0f, heightDp = 1000f, index = 0, isFixedPage = true),
        )
        val resolved = resolveBestAnchor(docYDp = 65f, anchors = mixed)
        assertEquals("pdf:page-0", resolved?.id)

        val textOnly = resolveBestAnchor(docYDp = 65f, anchors = textAnchors)
        assertEquals("b1", textOnly?.id)
    }

    @Test
    fun addStrokeToStateClustersNearbyStrokesAndSplitsDistantOnes() {
        var state = PenState()
        // Stroke 1 near b1 (y = 65..80)
        state = addStrokeToState(
            state = state,
            color = 0xFF000000L,
            docPoints = listOf(PenPoint(100f, 65f), PenPoint(140f, 80f)),
            anchors = textAnchors,
        )
        assertEquals(1, state.groups.size)
        assertEquals("b1", state.groups[0].anchorId)
        assertEquals(60f, state.groups[0].fallbackTopY)
        // Stored relative to b1's topYDp (60f)
        assertEquals(5f, state.strokes[0].points[0].y)

        // Stroke 2 within 40dp -> joins the same group
        state = addStrokeToState(
            state = state,
            color = 0xFF000000L,
            docPoints = listOf(PenPoint(150f, 70f), PenPoint(170f, 95f)),
            anchors = textAnchors,
        )
        assertEquals(1, state.groups.size)
        assertEquals(2, state.groups[0].strokeIds.size)

        // Stroke 3 far away (y = 300) -> creates a new group anchored to b2
        state = addStrokeToState(
            state = state,
            color = 0xFF000000L,
            docPoints = listOf(PenPoint(100f, 300f), PenPoint(140f, 320f)),
            anchors = textAnchors,
        )
        assertEquals(2, state.groups.size)
        assertNotEquals(state.groups[0].id, state.groups[1].id)
        assertEquals("b2", state.groups[1].anchorId)
    }

    @Test
    fun lassoSelectsAndMovesGroupWithReAnchoring() {
        var state = addStrokeToState(
            state = PenState(),
            color = 0xFF000000L,
            docPoints = listOf(PenPoint(100f, 65f), PenPoint(140f, 80f)),
            anchors = textAnchors,
        )
        val groupId = state.groups.single().id

        val polygon = listOf(
            Offset(90f, 55f),
            Offset(150f, 55f),
            Offset(150f, 90f),
            Offset(90f, 90f),
        )
        val hits = findHitsInPolygon(polygon, state.strokes, state.groups, textAnchors)
        assertEquals(setOf(groupId), hits)

        // Move down by +60dp (from y=65 to y=125 -> re-anchors from b1 to b2)
        state = moveStrokeGroups(state, hits, Offset(20f, 60f), textAnchors)
        val movedGroup = state.groups.single()
        assertEquals("b2", movedGroup.anchorId)
        assertEquals(120f, movedGroup.fallbackTopY)
        assertEquals(120f, state.strokes.single().points[0].x)
        assertEquals(5f, state.strokes.single().points[0].y) // 125 - 120 = 5
    }

    @Test
    fun inkMlSerializerRoundTripsTraceGroupsAndAnchors() {
        val state = addStrokeToState(
            state = PenState(),
            color = 0xFFFF0000L,
            docPoints = listOf(PenPoint(10f, 65f, 0.8f), PenPoint(20f, 75f, 0.9f)),
            anchors = textAnchors,
        )
        val json = Json
        val encoded = json.encodeToString(PenStateInkMLSerializer, state)
        val decoded = json.decodeFromString(PenStateInkMLSerializer, encoded)

        assertEquals(1, decoded.strokes.size)
        assertEquals(1, decoded.groups.size)
        val g = decoded.groups.single()
        assertEquals("b1", g.anchorId)
        assertEquals(60f, g.fallbackTopY)
        assertEquals(listOf(decoded.strokes.single().id), g.strokeIds)
        assertTrue(decoded.strokes.single().points.isNotEmpty())
        assertNotNull(g.id)
    }
}
