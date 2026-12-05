package org.twonote.plugins.sync

import org.twonote.api.TwoNoteKernel
import org.twonote.api.HostEnv
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileWriteBytesRequest
import org.twonote.api.extensions.logD
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.logW
import org.twonote.plugins.sync.crypto.SyncCrypto
import org.twonote.plugins.sync.crdt.NoteDocument
import org.twonote.plugins.sync.parser.TwoNoteSerializer

/**
 * Manages periodic CRDT snapshot compaction.
 *
 * Snapshot payload format:
 * ```
 * [magic: 4 bytes = 0xFF 0x59 0x52 0x53]  // 0xFF + "YRS"
 * [yrs_binary: remaining bytes]             // NoteDocument.encodeUpdate(null)
 * ```
 *
 * Snapshots carry the full Yrs op log so a cold-starting device restores the
 * exact CRDT state (char IDs included) without replaying every update from seq=0.
 */
class SnapshotManager(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
    private val noteIndex: NoteIndex,
) {
    companion object {
        /** Minimum number of deltas since the last snapshot before compaction runs. */
        const val COMPACTION_THRESHOLD = 100

        private val MAGIC = byteArrayOf(0xFF.toByte(), 0x59, 0x52, 0x53)
    }

    /**
     * Upload a new snapshot if enough deltas have accumulated since the last one.
     *
     * @param docState Full Yrs op log — [NoteDocument.encodeUpdate] called with null.
     */
    internal suspend fun maybeCompact(
        noteId: String,
        path: String,
        rawNoteKey: ByteArray,
        api: SyncApi,
        currentSeq: Long,
        docState: ByteArray,
    ) {
        val lastSnapshotSeq     = stateStore.loadLastSnapshotSeq(noteId)
        val deltasSinceSnapshot = currentSeq - lastSnapshotSeq
        kernel.logD("maybeCompact: noteId=$noteId currentSeq=$currentSeq lastSnapshotSeq=$lastSnapshotSeq deltasSince=$deltasSinceSnapshot threshold=$COMPACTION_THRESHOLD")

        if (deltasSinceSnapshot < COMPACTION_THRESHOLD) {
            kernel.logD("maybeCompact: threshold not reached, skipping")
            return
        }

        kernel.logI("maybeCompact: compacting noteId=$noteId ($deltasSinceSnapshot deltas since last snapshot)")

        val payload    = MAGIC + docState
        val ciphertext = SyncCrypto.encryptNote(rawNoteKey, payload)
        kernel.logD("maybeCompact: encrypted snapshot size=${ciphertext.size}B for $noteId")

        val prepare = api.prepareSnapshot(noteId)
        kernel.logD("maybeCompact: got presigned PUT URL for snapshotId=${prepare.snapshotId}")

        try {
            api.uploadSnapshot(prepare.presignedPutUrl, ciphertext)
            kernel.logI("maybeCompact: uploaded snapshot to S3 for noteId=$noteId snapshotId=${prepare.snapshotId}")
        } catch (e: Exception) {
            kernel.logE("maybeCompact: S3 upload failed for noteId=$noteId snapshotId=${prepare.snapshotId}", e)
            return
        }

        api.confirmSnapshot(noteId, prepare.snapshotId, seqUpTo = currentSeq)
        stateStore.saveLastSnapshotSeq(noteId, currentSeq)
        kernel.logI("maybeCompact: confirmed snapshot seqUpTo=$currentSeq for noteId=$noteId")
    }

    /**
     * Bootstrap a note from a server snapshot on first sync (cold-start).
     *
     * Applies the Yrs op log to [doc], writes the reconstructed file to [path],
     * and returns `seqUpTo` so the caller pulls only incremental updates after that.
     *
     * Returns `null` if no snapshot exists or the payload is unrecognised.
     */
    internal suspend fun bootstrapFromSnapshot(
        noteId: String,
        path: String,
        rawNoteKey: ByteArray,
        api: SyncApi,
        doc: NoteDocument,
        writeToDisk: Boolean = true,
    ): Long? {
        kernel.logD("bootstrapFromSnapshot: checking for snapshot noteId=$noteId")
        val snapshot = api.getLatestSnapshot(noteId)
        if (snapshot == null) {
            kernel.logD("bootstrapFromSnapshot: no snapshot found for $noteId")
            return null
        }

        kernel.logI("bootstrapFromSnapshot: downloading snapshot seqUpTo=${snapshot.seqUpTo} for $noteId")

        val ciphertext = try {
            api.downloadSnapshot(snapshot.presignedGetUrl)
        } catch (e: Exception) {
            kernel.logE("bootstrapFromSnapshot: download failed for $noteId", e)
            return null
        }

        val plaintext = SyncCrypto.decryptNote(rawNoteKey, ciphertext)

        if (!hasValidMagic(plaintext)) {
            kernel.logW("bootstrapFromSnapshot: unrecognised snapshot payload for $noteId, ignoring")
            return null
        }

        val yrsBinary = plaintext.copyOfRange(MAGIC.size, plaintext.size)
        doc.applyUpdate(yrsBinary)

        if (writeToDisk) {
            val serialized = TwoNoteSerializer.serialize(doc.toNoteContent())
            kernel.sendRequest<Unit>("org.twonote.io", "workspace.writeBytes", FileWriteBytesRequest(path, serialized.encodeToByteArray())).getOrThrow()
        }
        stateStore.saveLastSnapshotSeq(noteId, snapshot.seqUpTo)
        stateStore.saveLastSeq(noteId, snapshot.seqUpTo)
        kernel.logI("bootstrapFromSnapshot: restored snapshot seqUpTo=${snapshot.seqUpTo} (writeToDisk=$writeToDisk) for $path")
        return snapshot.seqUpTo
    }

    private fun hasValidMagic(payload: ByteArray): Boolean {
        if (payload.size < MAGIC.size) return false
        return MAGIC.indices.all { payload[it] == MAGIC[it] }
    }
}
