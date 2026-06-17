package org.twonote.plugins.pen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.decodeBase64

class PenSerializationTest {

    @Test
    fun testEmptyPenStateRoundtrip() {
        val state = PenState(strokeWidth = 5f, strokes = emptyList())
        
        val json = Json { ignoreUnknownKeys = true }
        val serializedJson = json.encodeToString(PenStateInkMLSerializer, state)

        // Decode the JSON string to get the Base64 string, then decode Base64
        val base64 = json.decodeFromString<String>(serializedJson)
        val xmlBytes = base64.decodeBase64()?.toByteArray() ?: byteArrayOf()
        val xml = xmlBytes.decodeToString()

        // Verify XML structure
        assertTrue(xml.contains("<ink xmlns=\"http://www.w3.org/2003/InkML\">"))
        assertTrue(xml.contains("<traceFormat>"))
        
        // Deserialize
        val decoded = json.decodeFromString(PenStateInkMLSerializer, serializedJson)
        
        assertEquals(state.strokeWidth, decoded.strokeWidth)
        assertEquals(state.strokes.size, decoded.strokes.size)
    }

    @Test
    fun testPenStateRoundtripWithStrokes() {
        val stroke1 = PenStroke(
            color = 0xFFFF0000L,
            points = listOf(
                PenPoint(10f, 20f, 0.5f),
                PenPoint(15f, 25f, 0.8f)
            )
        )
        val stroke2 = PenStroke(
            color = 0xFF00FF00L,
            points = listOf(
                PenPoint(100f, 200f, 1.0f),
                PenPoint(110f, 210f, 1.0f)
            )
        )
        val state = PenState(strokeWidth = 4f, strokes = listOf(stroke1, stroke2))

        val json = Json { ignoreUnknownKeys = true }
        val serializedJson = json.encodeToString(PenStateInkMLSerializer, state)
        
        val base64 = json.decodeFromString<String>(serializedJson)
        val xmlBytes = base64.decodeBase64()?.toByteArray() ?: byteArrayOf()
        val xml = xmlBytes.decodeToString()

        // Verify details in XML
        assertTrue(xml.contains("brush_0"))
        assertTrue(xml.contains("brush_1"))
        assertTrue(xml.contains("#FFFF0000"))
        assertTrue(xml.contains("#FF00FF00"))
        assertTrue(xml.contains("10.0 20.0 0.5"))

        val decoded = json.decodeFromString(PenStateInkMLSerializer, serializedJson)

        assertEquals(state.strokeWidth, decoded.strokeWidth)
        assertEquals(state.strokes.size, decoded.strokes.size)
        
        // Compare stroke 1
        assertEquals(stroke1.color, decoded.strokes[0].color)
        assertEquals(stroke1.points.size, decoded.strokes[0].points.size)
        assertEquals(stroke1.points[0].x, decoded.strokes[0].points[0].x)
        assertEquals(stroke1.points[0].y, decoded.strokes[0].points[0].y)
        assertEquals(stroke1.points[0].pressure, decoded.strokes[0].points[0].pressure)

        // Compare stroke 2
        assertEquals(stroke2.color, decoded.strokes[1].color)
        assertEquals(stroke2.points.size, decoded.strokes[1].points.size)
        assertEquals(stroke2.points[0].x, decoded.strokes[1].points[0].x)
        assertEquals(stroke2.points[0].y, decoded.strokes[1].points[0].y)
        assertEquals(stroke2.points[0].pressure, decoded.strokes[1].points[0].pressure)
    }
}
