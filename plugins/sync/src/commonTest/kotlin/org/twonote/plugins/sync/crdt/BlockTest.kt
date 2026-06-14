package org.twonote.plugins.sync.crdt

import org.twonote.plugins.sync.parser.*
import kotlinx.serialization.json.*

import kotlin.test.Test
import kotlin.test.assertEquals

class BlockTest {
    @Test
    fun testConcurrentInserts() {
        val docA = NoteDocument()
        
        val initialContent = NoteContent(
            pluginData = emptyMap(),
            penData = PenData(emptyMap(), emptyMap()),
            body = "Line 1\nLine 2",
            needsIdRewrite = false
        )
        
        docA.loadFromContent(initialContent)
        
        val docB = NoteDocument()
        
        // Initial sync: device B downloads device A's state
        val updateA0 = docA.encodeUpdate()
        docB.applyUpdate(updateA0)
        
        // Now both have synced state.
        // Client A changes line 1
        val contentA = initialContent.copy(body = "Client A\nLine 1\nLine 2")
        docA.loadFromContent(contentA)
        
        // Client B changes line 2
        val contentB = initialContent.copy(body = "Line 1\nLine 2\nClient B")
        docB.loadFromContent(contentB)
        
        println("A before sync:")
        docA.toNoteContent().body.split("\n").forEach { println(" - $it") }
        println("B before sync:")
        docB.toNoteContent().body.split("\n").forEach { println(" - $it") }
        
        // Sync
        val svB = docB.encodeStateVector()
        val updateA1 = docA.encodeUpdate(svB)
        docB.applyUpdate(updateA1)
        
        val svA = docA.encodeStateVector()
        val updateB1 = docB.encodeUpdate(svA)
        docA.applyUpdate(updateB1)
        
        val finalA = docA.toNoteContent().body
        val finalB = docB.toNoteContent().body
        
        println("Final A:\n$finalA")
        println("Final B:\n$finalB")
        assertEquals(finalA, finalB)
        assertEquals("Client A\nLine 1\nLine 2\nClient B", finalA)
    }

    @Test
    fun testConcurrentMiddleInserts() {
        val docA = NoteDocument()
        val docB = NoteDocument()
        
        val initialContent = NoteContent(
            pluginData = emptyMap(),
            penData = PenData(emptyMap(), emptyMap()),
            body = "Hier steht Text\nBier\nBrot\n\nHallo",
            needsIdRewrite = false
        )
        docA.loadFromContent(initialContent)
        docB.applyUpdate(docA.encodeUpdate())
        
        // Client A adds "Ja"
        docA.loadFromContent(initialContent.copy(body = "Hier steht Text\nBier\nBrot\nJa\n\nHallo"))
        
        // Client B adds "Nein" concurrently at the same place
        docB.loadFromContent(initialContent.copy(body = "Hier steht Text\nBier\nBrot\nNein\n\nHallo"))
        
        // Sync A -> B
        docB.applyUpdate(docA.encodeUpdate(docB.encodeStateVector()))
        
        // Sync B -> A
        docA.applyUpdate(docB.encodeUpdate(docA.encodeStateVector()))
        
        val finalA = docA.toNoteContent().body
        val finalB = docB.toNoteContent().body
        
        assertEquals(finalA, finalB)
        
        // Both "Ja" and "Nein" should be present, in some order.
        val containsJa = finalA.contains("Ja")
        val containsNein = finalA.contains("Nein")
        assertEquals(true, containsJa && containsNein, "Expected both 'Ja' and 'Nein' to be preserved, but got: \n$finalA")
    }

    @Test
    fun testConsecutiveNewlines() {
        val docA = NoteDocument()
        val docB = NoteDocument()

        val initialContent = NoteContent(
            pluginData = emptyMap(),
            penData = PenData(emptyMap(), emptyMap()),
            body = "A\nB",
            needsIdRewrite = false
        )
        docA.loadFromContent(initialContent)
        docB.applyUpdate(docA.encodeUpdate())

        // Client A adds 4 empty lines between A and B
        docA.loadFromContent(initialContent.copy(body = "A\n\n\n\n\nB"))

        // Sync A -> B
        docB.applyUpdate(docA.encodeUpdate(docB.encodeStateVector()))

        val finalA = docA.toNoteContent().body
        val finalB = docB.toNoteContent().body

        assertEquals("A\n\n\n\n\nB", finalA)
        assertEquals("A\n\n\n\n\nB", finalB)
    }

    @Test
    fun testTrailingNewlines() {
        val docA = NoteDocument()
        val docB = NoteDocument()

        val initialContent = NoteContent(
            pluginData = emptyMap(),
            penData = PenData(emptyMap(), emptyMap()),
            body = "A\nB",
            needsIdRewrite = false
        )
        docA.loadFromContent(initialContent)
        docB.applyUpdate(docA.encodeUpdate())

        // Client A adds trailing newlines
        docA.loadFromContent(initialContent.copy(body = "A\nB\n\n\n"))

        // Sync A -> B
        docB.applyUpdate(docA.encodeUpdate(docB.encodeStateVector()))

        val finalA = docA.toNoteContent().body
        val finalB = docB.toNoteContent().body

        assertEquals("A\nB\n\n\n", finalA)
        assertEquals("A\nB\n\n\n", finalB)
    }
}

