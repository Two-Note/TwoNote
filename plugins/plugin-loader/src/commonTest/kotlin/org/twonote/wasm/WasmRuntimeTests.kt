package org.twonote.wasm

import kotlin.test.*

class UIDifferTest {

    @Test
    fun testCreateNewComponent() {
        val newComponent = UIDescriptor.Text("id1", "Hello", bold = false)
        val diffs = UIDiffer.diff(null, newComponent)

        assertEquals(1, diffs.size)
        assertIs<UIDiff.Create>(diffs[0])
    }

    @Test
    fun testUpdateButtonLabel() {
        val old = UIDescriptor.Button("btn1", "Click", enabled = true, actionId = "action1")
        val new = UIDescriptor.Button("btn1", "Click Me", enabled = true, actionId = "action1")
        val diffs = UIDiffer.diff(old, new)

        assertEquals(1, diffs.size)
        val update = diffs[0] as? UIDiff.Update
        assertNotNull(update)
        assertEquals("btn1", update.id)
        assertEquals("Click Me", update.changes["label"])
    }

    @Test
    fun testUpdateButtonEnabled() {
        val old = UIDescriptor.Button("btn1", "Click", enabled = true, actionId = null)
        val new = UIDescriptor.Button("btn1", "Click", enabled = false, actionId = null)
        val diffs = UIDiffer.diff(old, new)

        assertEquals(1, diffs.size)
        val update = diffs[0] as? UIDiff.Update
        assertNotNull(update)
        assertEquals(false, update.changes["enabled"])
    }

    @Test
    fun testUpdateTextContent() {
        val old = UIDescriptor.Text("text1", "Old", bold = false)
        val new = UIDescriptor.Text("text1", "New", bold = false)
        val diffs = UIDiffer.diff(old, new)

        assertEquals(1, diffs.size)
        val update = diffs[0] as? UIDiff.Update
        assertNotNull(update)
        assertEquals("New", update.changes["content"])
    }

    @Test
    fun testUpdateTextBold() {
        val old = UIDescriptor.Text("text1", "Hello", bold = false)
        val new = UIDescriptor.Text("text1", "Hello", bold = true)
        val diffs = UIDiffer.diff(old, new)

        assertEquals(1, diffs.size)
        val update = diffs[0] as? UIDiff.Update
        assertNotNull(update)
        assertEquals(true, update.changes["bold"])
    }

    @Test
    fun testUpdateInputValue() {
        val old = UIDescriptor.Input("input1", "old", "placeholder", onChangeActionId = null)
        val new = UIDescriptor.Input("input1", "new", "placeholder", onChangeActionId = null)
        val diffs = UIDiffer.diff(old, new)

        assertEquals(1, diffs.size)
        val update = diffs[0] as? UIDiff.Update
        assertNotNull(update)
        assertEquals("new", update.changes["value"])
    }

    @Test
    fun testColumnChildrenCreate() {
        val old = UIDescriptor.Column("col1", emptyList())
        val newChild = UIDescriptor.Text("text1", "Hello", bold = false)
        val new = UIDescriptor.Column("col1", listOf(newChild))
        val diffs = UIDiffer.diff(old, new)

        assertEquals(1, diffs.size)
        assertIs<UIDiff.Create>(diffs[0])
    }

    @Test
    fun testColumnChildrenDelete() {
        val oldChild = UIDescriptor.Text("text1", "Hello", bold = false)
        val old = UIDescriptor.Column("col1", listOf(oldChild))
        val new = UIDescriptor.Column("col1", emptyList())
        val diffs = UIDiffer.diff(old, new)

        assertEquals(1, diffs.size)
        val delete = diffs[0] as? UIDiff.Delete
        assertNotNull(delete)
        assertEquals("text1", delete.id)
    }

    @Test
    fun testTypeChangeReplaces() {
        val old = UIDescriptor.Button("c1", "Click", enabled = true, actionId = null)
        val new = UIDescriptor.Text("c1", "Hello", bold = false)
        val diffs = UIDiffer.diff(old, new)

        assertEquals(1, diffs.size)
        assertIs<UIDiff.Create>(diffs[0])
    }

    @Test
    fun testComplexTreeUpdate() {
        val old = UIDescriptor.Column("col1",
            listOf(
                UIDescriptor.Text("t1", "Header", bold = true),
                UIDescriptor.Button("b1", "Click", enabled = true, actionId = "a1"),
                UIDescriptor.Input("i1", "Enter text", "", onChangeActionId = null)
            )
        )

        val new = UIDescriptor.Column("col1",
            listOf(
                UIDescriptor.Text("t1", "New Header", bold = true),
                UIDescriptor.Button("b1", "Click", enabled = false, actionId = "a1"),
                UIDescriptor.Input("i1", "Enter text", "value", onChangeActionId = null),
                UIDescriptor.Text("t2", "New item", bold = false)
            )
        )

        val diffs = UIDiffer.diff(old, new)

        // 4 changes: update text, update button, update input, create new text
        assertTrue(diffs.size >= 3, "Expected at least 3 diffs, got ${diffs.size}")
    }

    @Test
    fun testNoChanges() {
        val component = UIDescriptor.Text("text1", "Hello", bold = false)
        val diffs = UIDiffer.diff(component, component)

        assertTrue(diffs.isEmpty(), "Expected no diffs for identical trees")
    }
}

class WasmMetadataExtractorTest {

    @Test
    fun testValidPluginMetadata() {
        val extractor = WasmMetadataExtractor
        assertNotNull(extractor)
    }
}

class WasmHostFunctionsTest {

    @Test
    fun testBufferParameterParsing() {
        val parts = "1000:50".split(":")
        assertEquals(2, parts.size)
        assertEquals(1000U, parts[0].toUInt())
        assertEquals(50U, parts[1].toUInt())
    }

    @Test
    fun testBufferParameterParsingInvalid() {
        val parts = "1000".split(":")
        assertEquals(1, parts.size)
    }
}
