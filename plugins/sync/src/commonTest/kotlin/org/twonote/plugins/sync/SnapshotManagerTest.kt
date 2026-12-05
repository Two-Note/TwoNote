package org.twonote.plugins.sync

import kotlinx.coroutines.test.runTest
import org.twonote.plugins.sync.crdt.NoteDocument
import org.twonote.plugins.sync.crypto.SyncCrypto
import org.twonote.plugins.sync.parser.TwoNoteParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SnapshotManagerTest {

    @Test
    fun `maybeCompact skips below threshold and uploads+confirms at threshold`() = runTest {
        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)
        val index = NoteIndex(kernel)
        val snapshots = SnapshotManager(kernel, store, index)
        val api = FakeSyncApi()
        val key = SyncCrypto.generateNoteKey()

        val doc = NoteDocument()
        doc.loadFromContent(TwoNoteParser.parse("# Hello\n\nSnapshot body"))
        val state = doc.encodeUpdate(null)

        // Below threshold -> no snapshot created
        snapshots.maybeCompact("n1", "hello.md", key, api, currentSeq = 50L, docState = state)
        assertNull(api.getLatestSnapshot("n1"))
        assertEquals(0L, store.loadLastSnapshotSeq("n1"))

        // At threshold -> snapshot uploaded, confirmed, and persisted
        snapshots.maybeCompact(
            "n1",
            "hello.md",
            key,
            api,
            currentSeq = SnapshotManager.COMPACTION_THRESHOLD.toLong(),
            docState = state,
        )
        val latest = api.getLatestSnapshot("n1")
        assertNotNull(latest)
        assertEquals(SnapshotManager.COMPACTION_THRESHOLD.toLong(), latest.seqUpTo)
        assertEquals(SnapshotManager.COMPACTION_THRESHOLD.toLong(), store.loadLastSnapshotSeq("n1"))

        // Bootstrap into a fresh NoteDocument on another device
        val freshKernel = FakeSyncKernel()
        val freshStore = StateStore(freshKernel)
        val freshSnapshots = SnapshotManager(freshKernel, freshStore, NoteIndex(freshKernel))
        val freshDoc = NoteDocument()

        val restoredSeq = freshSnapshots.bootstrapFromSnapshot("n1", "hello.md", key, api, freshDoc)
        assertEquals(SnapshotManager.COMPACTION_THRESHOLD.toLong(), restoredSeq)
        val restoredText = freshKernel.files["hello.md"]?.decodeToString() ?: ""
        assertTrue(restoredText.contains("Snapshot body"))
    }
}
