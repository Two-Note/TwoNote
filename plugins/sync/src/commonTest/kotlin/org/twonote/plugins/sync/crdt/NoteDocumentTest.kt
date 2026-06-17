package org.twonote.plugins.sync.crdt

import org.twonote.sync.crdt.YDocWrapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextDiffTest {

    // ── myersDiff ────────────────────────────────────────────────────────────

    private fun applyOps(a: String, ops: List<TextEdit>): String {
        val sb = StringBuilder()
        for (op in ops) {
            when (op) {
                is TextEdit.Equal  -> sb.append(op.text)
                is TextEdit.Insert -> sb.append(op.text)
                is TextEdit.Delete -> { /* skip */ }
            }
        }
        return sb.toString()
    }

    private fun assertDiff(a: String, b: String) {
        val ops = myersDiff(a, b)
        // Applying ops to a must produce b
        assertEquals(b, applyOps(a, ops), "diff($a, $b) produced wrong result")
        // Every Equal segment must actually match in both a and b
        var ia = 0; var ib = 0
        for (op in ops) {
            when (op) {
                is TextEdit.Equal  -> {
                    assertEquals(a.substring(ia, ia + op.text.length), op.text, "Equal mismatch in a")
                    assertEquals(b.substring(ib, ib + op.text.length), op.text, "Equal mismatch in b")
                    ia += op.text.length; ib += op.text.length
                }
                is TextEdit.Delete -> { ia += op.text.length }
                is TextEdit.Insert -> { ib += op.text.length }
            }
        }
        assertEquals(a.length, ia, "Did not consume all of a")
        assertEquals(b.length, ib, "Did not consume all of b")
    }

    @Test fun emptyToEmpty()    { assertEquals(emptyList(), myersDiff("", "")) }
    @Test fun emptyToText()     { assertEquals(listOf(TextEdit.Insert("hi")), myersDiff("", "hi")) }
    @Test fun textToEmpty()     { assertEquals(listOf(TextEdit.Delete("hi")), myersDiff("hi", "")) }
    @Test fun identical()       { assertEquals(listOf(TextEdit.Equal("abc")), myersDiff("abc", "abc")) }

    @Test fun singleCharInsert() { assertDiff("ac", "abc") }
    @Test fun singleCharDelete() { assertDiff("abc", "ac") }
    @Test fun singleCharReplace() { assertDiff("abc", "axc") }

    @Test fun appendToEnd()     { assertDiff("hello", "hello world") }
    @Test fun prependToStart()  { assertDiff("world", "hello world") }
    @Test fun deleteFromEnd()   { assertDiff("hello world", "hello") }
    @Test fun deleteFromStart() { assertDiff("hello world", "world") }

    @Test fun multipleEdits()   { assertDiff("abcde", "axcye") }

    @Test fun totalReplace()    { assertDiff("aaa", "bbb") }

    @Test fun longCommonPrefix() {
        val prefix = "a".repeat(100)
        assertDiff("${prefix}old", "${prefix}new")
    }

    @Test fun longCommonSuffix() {
        val suffix = "z".repeat(100)
        assertDiff("old${suffix}", "new${suffix}")
    }

    @Test fun noteBodyAppend() {
        val original = "# Note\n\nSome content here."
        val edited   = "# Note\n\nSome content here.\n\ntest"
        assertDiff(original, edited)
        val ops = myersDiff(original, edited)
        // Should have an Equal covering the original, then Insert of the new text
        val equalOps  = ops.filterIsInstance<TextEdit.Equal>()
        val insertOps = ops.filterIsInstance<TextEdit.Insert>()
        val deleteOps = ops.filterIsInstance<TextEdit.Delete>()
        assertTrue(equalOps.isNotEmpty(), "Expected Equal ops for unchanged prefix")
        assertTrue(insertOps.isNotEmpty(), "Expected Insert ops for new text")
        assertTrue(deleteOps.isEmpty(), "Expected no Delete ops for pure append")
    }

    @Test fun minimality() {
        // Replacing one character should produce exactly 1 Delete and 1 Insert, not a full rewrite
        val ops = myersDiff("abcde", "abXde")
        assertEquals(1, ops.filterIsInstance<TextEdit.Delete>().size)
        assertEquals(1, ops.filterIsInstance<TextEdit.Insert>().size)
        val equalText = ops.filterIsInstance<TextEdit.Equal>().joinToString("") { it.text }
        assertEquals("abde", equalText)
    }
}

class ApplyDiffTest {

    private fun roundTrip(a: String, b: String): String {
        val doc  = YDocWrapper()
        val text = doc.getText("body")
        if (a.isNotEmpty()) text.insert(0, a)
        applyDiff(text, myersDiff(a, b))
        return text.getContent()
    }

    @Test fun emptyToText()      { assertEquals("hello", roundTrip("", "hello")) }
    @Test fun textToEmpty()      { assertEquals("", roundTrip("hello", "")) }
    @Test fun identical()        { assertEquals("abc", roundTrip("abc", "abc")) }
    @Test fun appendChar()       { assertEquals("abcd", roundTrip("abc", "abcd")) }
    @Test fun deleteChar()       { assertEquals("ac", roundTrip("abc", "ac")) }
    @Test fun replaceChar()      { assertEquals("axc", roundTrip("abc", "axc")) }
    @Test fun appendLine()       { assertEquals("line1\nline2", roundTrip("line1", "line1\nline2")) }

    @Test fun preservesRemoteEdits() {
        // Simulate two devices: device A and device B both start from "hello".
        // Device A appends " world" (file edit → CRDT via diff).
        // Device B independently appended " there" already into its CRDT.
        // Device A's diff should only insert " world" chars, leaving B's range untouched.
        val docA = YDocWrapper()
        val docB = YDocWrapper()
        val textA = docA.getText("body")
        val textB = docB.getText("body")

        // Both start with same content
        textA.insert(0, "hello")
        val initialUpdate = docA.encodeUpdate(null)
        docB.applyUpdate(initialUpdate)

        // Device B appends " there" directly as a CRDT op (simulating remote edit)
        textB.insert(5, " there")
        val remoteDelta = docB.encodeUpdate(docA.encodeStateVector())

        // Device A's file now says "hello world" (local edit via file write)
        applyDiff(textA, myersDiff("hello", "hello world"))

        // Device A pulls B's remote delta
        docA.applyUpdate(remoteDelta)

        // Both should now have both edits merged (exact order depends on Yrs clock)
        val result = textA.getContent()
        assertTrue(result.contains("hello"),  "Lost original content")
        assertTrue(result.contains("world"),  "Lost local edit")
        assertTrue(result.contains("there"),  "Lost remote edit")
    }
}

class NoteDocumentSyncTest {

    private fun makeDoc(body: String): NoteDocument {
        val doc = NoteDocument()
        if (body.isNotEmpty()) {
            doc.loadFromContent(makeContent(body))
        }
        return doc
    }

    private fun makeContent(body: String) = org.twonote.plugins.sync.parser.NoteContent(
        pluginData = emptyMap(),
        penData    = org.twonote.plugins.sync.parser.PenData(emptyMap(), emptyMap()),
        body       = body,
        needsIdRewrite = false,
    )

    @Test fun firstLoadSetsBody() {
        val doc = NoteDocument()
        doc.loadFromContent(makeContent("hello"))
        assertEquals("hello", doc.toNoteContent().body)
    }

    @Test fun secondLoadWithSameBodyIsNoop() {
        val doc = makeDoc("hello")
        val svBefore = doc.encodeStateVector()
        doc.loadFromContent(makeContent("hello"))
        val svAfter = doc.encodeStateVector()
        assertTrue(svBefore.contentEquals(svAfter), "State vector must not change when content is identical")
    }

    @Test fun appendedTextIsPushed() {
        val doc = makeDoc("hello")
        val svAfterFirst = doc.encodeStateVector()

        doc.loadFromContent(makeContent("hello world"))

        val svAfterEdit = doc.encodeStateVector()
        assertTrue(!svAfterFirst.contentEquals(svAfterEdit), "State vector must change after append")
        assertEquals("hello world", doc.toNoteContent().body)
    }

    @Test fun deletedTextIsPushed() {
        val doc = makeDoc("hello world")
        doc.loadFromContent(makeContent("hello"))
        assertEquals("hello", doc.toNoteContent().body)
    }

    @Test fun midStringEditIsPushed() {
        val doc = makeDoc("hello world")
        doc.loadFromContent(makeContent("hello there"))
        assertEquals("hello there", doc.toNoteContent().body)
    }

    @Test fun remoteAndLocalEditsAreMerged() {
        // Device A: starts with "hello", user appends " world" to file
        val docA = NoteDocument()
        docA.loadFromContent(makeContent("hello"))
        val svA = docA.encodeStateVector()

        // Device B: synced from A, user types " there" directly as CRDT op
        val docB = NoteDocument()
        docB.applyUpdate(docA.encodeUpdate(null))
        val ydocB  = YDocWrapper()
        // We need raw access — simulate by building a second NoteDocument
        // and applying a manual CRDT insert via a helper wrapper doc.
        // Instead: load "hello there" into docB via loadFromContent (the normal path).
        docB.loadFromContent(makeContent("hello there"))
        val deltaB = docB.encodeUpdate(svA)

        // Device A: file now says "hello world"
        docA.loadFromContent(makeContent("hello world"))

        // A pulls B's delta
        docA.applyUpdate(deltaB)

        val result = docA.toNoteContent().body
        assertTrue(result.contains("hello"),  "Lost prefix")
        assertTrue(result.contains("world"),  "Lost A's edit")
        assertTrue(result.contains("there"),  "Lost B's edit")
    }

    @Test fun testPenStrokesDeletionSync() {
        val docA = NoteDocument()
        val contentWithStroke = org.twonote.plugins.sync.parser.NoteContent(
            pluginData = emptyMap(),
            penData = org.twonote.plugins.sync.parser.PenData(
                strokes = mapOf("stroke1" to "<trace id=\"stroke1\">10 10 1</trace>"),
                groups = emptyMap()
            ),
            body = "hello",
            needsIdRewrite = false,
            hasPen = true
        )
        docA.loadFromContent(contentWithStroke)
        val svA = docA.encodeStateVector()

        val docB = NoteDocument()
        docB.applyUpdate(docA.encodeUpdate(null))
        
        // Verify B has the stroke
        assertEquals(1, docB.toNoteContent().penData.strokes.size)

        // Device A deletes the stroke
        val contentEmpty = org.twonote.plugins.sync.parser.NoteContent(
            pluginData = emptyMap(),
            penData = org.twonote.plugins.sync.parser.PenData(
                strokes = emptyMap(),
                groups = emptyMap()
            ),
            body = "hello",
            needsIdRewrite = false,
            hasPen = true
        )
        docA.loadFromContent(contentEmpty)
        val deltaA = docA.encodeUpdate(svA)

        // Device B applies Device A's deletion
        docB.applyUpdate(deltaA)

        // Verify B now has 0 strokes
        assertEquals(0, docB.toNoteContent().penData.strokes.size)
        assertTrue(docB.toNoteContent().hasPen)
    }
}
