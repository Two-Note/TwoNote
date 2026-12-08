package org.twonote.plugins.sync.parser

import org.twonote.plugins.sync.crdt.NoteDocument
import kotlin.test.Test
import kotlin.test.assertEquals

class InkMlAnchoredGroupTest {

    @Test
    fun inkMlParserAndSerializerPreserveAnchorAttributes() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ink xmlns="http://www.w3.org/2003/InkML">
              <traceGroup id="g1" anchorId="b2" fallbackY="120.0">
                <traceView traceDataRef="t1"/>
              </traceGroup>
              <trace id="t1" color="#FF000000" width="4.0">10 5 1.0, 20 15 1.0</trace>
            </ink>
        """.trimIndent()

        val parsed = InkMlParser.parseInkMl(xml)
        val group = parsed.penData.groups["g1"]!!
        assertEquals("b2", group.anchorId)
        assertEquals(120f, group.fallbackY)
        assertEquals(listOf("t1"), group.traceIds)

        val reserialized = InkMlSerializer.serialize(parsed.penData)
        val reparsed = InkMlParser.parse(reserialized)
        val group2 = reparsed.penData.groups["g1"]!!
        assertEquals("b2", group2.anchorId)
        assertEquals(120f, group2.fallbackY)
        assertEquals(listOf("t1"), group2.traceIds)
    }

    @Test
    fun noteDocumentCrdtSyncsAnchoredPenGroup() {
        val docA = NoteDocument()
        val docB = NoteDocument()

        val content = NoteContent(
            pluginData = emptyMap(),
            penData = PenData(
                strokes = mapOf("t1" to """<trace id="t1">10 5 1.0, 20 15 1.0</trace>"""),
                groups = mapOf("g1" to PenGroup(traceIds = listOf("t1"), transform = "", anchorId = "b2", fallbackY = 120f)),
            ),
            body = "Line 0\nLine 1\nLine 2",
            needsIdRewrite = false,
            hasPen = true,
        )

        docA.loadFromContent(content)
        docB.applyUpdate(docA.encodeUpdate())

        val synced = docB.toNoteContent()
        val syncedGroup = synced.penData.groups["g1"]!!
        assertEquals("b2", syncedGroup.anchorId)
        assertEquals(120f, syncedGroup.fallbackY)
        assertEquals(listOf("t1"), syncedGroup.traceIds)
    }
}
