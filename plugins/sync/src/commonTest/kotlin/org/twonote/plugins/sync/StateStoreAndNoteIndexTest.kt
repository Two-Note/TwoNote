package org.twonote.plugins.sync

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StateStoreAndNoteIndexTest {

    @Test
    fun `getOrCreateDeviceId returns stable persisted id`() = runTest {
        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)

        val first = store.getOrCreateDeviceId()
        val second = store.getOrCreateDeviceId()

        assertTrue(first.startsWith("device-"))
        assertEquals(first, second)
    }

    @Test
    fun `clearNoteState clears all per-note keys including lastSnapshotSeq`() = runTest {
        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)

        store.saveStateVector("n1", byteArrayOf(1, 2))
        store.saveDocState("n1", byteArrayOf(3, 4))
        store.saveLastSeq("n1", 42L)
        store.saveLastSnapshotSeq("n1", 40L)
        store.saveNoteKey("n1", "a2V5")

        store.clearNoteState("n1")

        assertNull(store.loadStateVector("n1"))
        assertNull(store.loadDocState("n1"))
        assertEquals(0L, store.loadLastSeq("n1"))
        assertEquals(0L, store.loadLastSnapshotSeq("n1"))
        assertNull(store.loadNoteKey("n1"))
    }

    @Test
    fun `NoteIndex put and removeByPath are safe under concurrent calls`() = runTest {
        val kernel = FakeSyncKernel()
        val index = NoteIndex(kernel)

        (1..20).map { i ->
            async { index.put("note-$i.md", "id-$i") }
        }.awaitAll()

        assertEquals(20, index.allPaths().size)
        assertEquals("id-7", index.noteIdForPath("note-7.md"))
        assertEquals("note-7.md", index.pathForNoteId("id-7"))

        index.removeByPath("note-7.md")
        assertNull(index.noteIdForPath("note-7.md"))
        assertNull(index.pathForNoteId("id-7"))
        assertEquals(19, index.allPaths().size)
    }

    @Test
    fun `normalizeServerUrl adds default scheme and strips trailing slashes`() {
        assertEquals("http://127.0.0.1:8090", normalizeServerUrl("127.0.0.1:8090"))
        assertEquals("http://localhost:8090", normalizeServerUrl("  localhost:8090/  "))
        assertEquals("https://sync.example.com", normalizeServerUrl("https://sync.example.com///"))
        assertEquals(DEFAULT_SYNC_SERVER_URL, normalizeServerUrl("   "))
    }
}
