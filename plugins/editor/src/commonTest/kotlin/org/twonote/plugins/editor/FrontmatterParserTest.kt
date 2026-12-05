package org.twonote.plugins.editor

import kotlinx.serialization.json.JsonPrimitive
import org.twonote.plugins.editor.models.EditorDocument
import org.twonote.plugins.editor.models.FrontmatterData
import org.twonote.plugins.editor.models.FrontmatterLayer
import org.twonote.plugins.editor.models.FrontmatterMeta
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FrontmatterParserTest {
    @Test
    fun roundTripsDocumentWithMetaAndLayers() {
        val doc = EditorDocument(
            frontmatter = FrontmatterData(
                layers = mapOf(
                    "org.twonote.background:background" to FrontmatterLayer(
                        plugin = "org.twonote.background:background",
                        data = mapOf("pattern" to JsonPrimitive("GRID")),
                    ),
                ),
            ),
            body = "# Hello\nWorld",
            meta = FrontmatterMeta(main_layer = "org.twonote.markdown:markdown"),
        )

        val serialized = FrontmatterParser.serialize(doc)
        val parsed = FrontmatterParser.parse(serialized)

        assertEquals(doc.meta.main_layer, parsed.meta.main_layer)
        assertEquals(doc.body, parsed.body)
        assertEquals(doc.frontmatter.layers.keys, parsed.frontmatter.layers.keys)
        assertEquals(
            JsonPrimitive("GRID"),
            parsed.frontmatter.layers["org.twonote.background:background"]?.data?.get("pattern"),
        )
    }

    @Test
    fun treatsPlainContentWithoutDelimitersAsBody() {
        val parsed = FrontmatterParser.parse("Just plain markdown")
        assertEquals("Just plain markdown", parsed.body)
        assertTrue(parsed.frontmatter.layers.containsKey("MAIN"))
    }

    @Test
    fun preservesBodyWhenFrontmatterJsonIsMalformed() {
        val raw = "---\n{not valid json\n---\nBody survives"
        val parsed = FrontmatterParser.parse(raw)
        assertEquals("Body survives", parsed.body)
        assertTrue(parsed.frontmatter.layers.containsKey("MAIN"))
    }
}
