package org.twonote.repositories

import io.ktor.server.plugins.NotFoundException
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greater
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.max
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.twonote.db.tables.NoteUpdates
import org.twonote.db.tables.Notes
import java.sql.Connection
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Persistent encrypted CRDT delta row mapped from `note_updates`. */
data class NoteUpdateRow(
    val id: UUID,
    val noteId: UUID,
    val deviceId: String,
    val seq: Long,
    val nonce: ByteArray,
    val ciphertext: ByteArray,
)

/** Repository for the append-only encrypted CRDT delta log (`note_updates`). */
interface NoteUpdateRepository {
    /**
     * Appends an encrypted CRDT delta for [noteId] and returns its assigned
     * monotonically increasing `seq` number.
     */
    fun push(noteId: UUID, deviceId: String, nonce: ByteArray, ciphertext: ByteArray): Long

    /**
     * Lists encrypted deltas for [noteId] with `seq > sinceSeq` in ascending `seq` order,
     * capped at [limit] rows.
     */
    fun listSince(noteId: UUID, sinceSeq: Long, limit: Int = DEFAULT_PAGE_LIMIT): List<NoteUpdateRow>

    companion object {
        const val DEFAULT_PAGE_LIMIT = 500
    }
}

/** Exposed/PostgreSQL implementation of [NoteUpdateRepository]. */
class ExposedNoteUpdateRepository : NoteUpdateRepository {

    /**
     * Assigns the next monotonic `seq` for [noteId] by locking the parent `notes` row
     * (`FOR UPDATE`) and querying `MAX(seq)` in SQL under `READ COMMITTED` isolation.
     *
     * Running under `READ COMMITTED` ensures that after acquiring the `notes` lock,
     * `MAX(seq)` sees any `note_updates` committed by a preceding concurrent transaction
     * (which would be hidden under `REPEATABLE READ`).
     */
    override fun push(noteId: UUID, deviceId: String, nonce: ByteArray, ciphertext: ByteArray): Long =
        transaction(transactionIsolation = Connection.TRANSACTION_READ_COMMITTED) {
            Notes.selectAll()
                .where { Notes.id eq noteId }
                .forUpdate()
                .firstOrNull()
                ?: throw NotFoundException("Note not found")

            val maxSeqExpr = NoteUpdates.seq.max()
            val maxSeq = NoteUpdates
                .select(maxSeqExpr)
                .where { NoteUpdates.noteId eq noteId }
                .firstOrNull()
                ?.get(maxSeqExpr)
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

    override fun listSince(noteId: UUID, sinceSeq: Long, limit: Int): List<NoteUpdateRow> = transaction {
        NoteUpdates
            .selectAll()
            .where { (NoteUpdates.noteId eq noteId) and (NoteUpdates.seq greater sinceSeq) }
            .orderBy(NoteUpdates.seq to SortOrder.ASC)
            .limit(limit)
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
