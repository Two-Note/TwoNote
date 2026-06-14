package org.twonote.repositories

import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greater
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.twonote.db.tables.NoteUpdates
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

data class NoteUpdateRow(
    val id: UUID,
    val noteId: UUID,
    val deviceId: String,
    val seq: Long,
    val nonce: ByteArray,
    val ciphertext: ByteArray,
)

object NoteUpdateRepository {

    /**
     * Assigns the next monotonic `seq` for `noteId` inside a transaction with a
     * `FOR UPDATE` row-level lock to prevent race conditions under concurrent pushes.
     *
     * Locks all existing rows for the note so no concurrent transaction can read a
     * stale max and produce a duplicate seq.
     *
     * Returns the assigned seq.
     */
    fun push(noteId: UUID, deviceId: String, nonce: ByteArray, ciphertext: ByteArray): Long =
        transaction {
            // Lock all existing update rows for this note.
            val maxSeq = NoteUpdates
                .selectAll()
                .where { NoteUpdates.noteId eq noteId }
                .forUpdate()
                .maxOfOrNull { it[NoteUpdates.seq] }
            val nextSeq = (maxSeq ?: 0L) + 1L

            val now = OffsetDateTime.now(ZoneOffset.UTC)
            NoteUpdates.insert {
                it[NoteUpdates.noteId]     = noteId
                it[NoteUpdates.deviceId]   = deviceId
                it[NoteUpdates.seq]        = nextSeq
                it[NoteUpdates.nonce]      = nonce
                it[NoteUpdates.ciphertext] = ciphertext
                it[NoteUpdates.createdAt]  = now
            }
            nextSeq
        }

    fun listSince(noteId: UUID, sinceSeq: Long): List<NoteUpdateRow> = transaction {
        NoteUpdates
            .selectAll()
            .where { (NoteUpdates.noteId eq noteId) and (NoteUpdates.seq greater sinceSeq) }
            .orderBy(NoteUpdates.seq to SortOrder.ASC)
            .map {
                NoteUpdateRow(
                    id         = it[NoteUpdates.id],
                    noteId     = it[NoteUpdates.noteId],
                    deviceId   = it[NoteUpdates.deviceId],
                    seq        = it[NoteUpdates.seq],
                    nonce      = it[NoteUpdates.nonce],
                    ciphertext = it[NoteUpdates.ciphertext],
                )
            }
    }
}
