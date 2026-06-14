package org.twonote.repositories

import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.twonote.db.tables.NoteSnapshots
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

data class NoteSnapshotRow(
    val id: UUID,
    val noteId: UUID,
    val s3Key: String,
    val seqUpTo: Long,
)

object NoteSnapshotRepository {

    fun create(noteId: UUID, s3Key: String): UUID = transaction {
        val id  = UUID.randomUUID()
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        NoteSnapshots.insert {
            it[NoteSnapshots.id]        = id
            it[NoteSnapshots.noteId]    = noteId
            it[NoteSnapshots.s3Key]     = s3Key
            it[NoteSnapshots.seqUpTo]   = 0L      // placeholder until confirmed
            it[NoteSnapshots.createdAt] = now
        }
        id
    }

    /** Creates a snapshot row with a caller-supplied [id] so the s3Key can embed it. */
    fun createWithId(id: UUID, noteId: UUID, s3Key: String) = transaction {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        NoteSnapshots.insert {
            it[NoteSnapshots.id]        = id
            it[NoteSnapshots.noteId]    = noteId
            it[NoteSnapshots.s3Key]     = s3Key
            it[NoteSnapshots.seqUpTo]   = 0L
            it[NoteSnapshots.createdAt] = now
        }
    }
    fun confirm(snapshotId: UUID, seqUpTo: Long): Boolean = transaction {
        val updated = NoteSnapshots.update({ NoteSnapshots.id eq snapshotId }) {
            it[NoteSnapshots.seqUpTo] = seqUpTo
        }
        updated > 0
    }

    fun findLatest(noteId: UUID): NoteSnapshotRow? = transaction {
        NoteSnapshots.selectAll()
            .where { NoteSnapshots.noteId eq noteId }
            .orderBy(NoteSnapshots.seqUpTo to SortOrder.DESC)
            .firstOrNull()
            ?.let {
                NoteSnapshotRow(
                    id      = it[NoteSnapshots.id],
                    noteId  = it[NoteSnapshots.noteId],
                    s3Key   = it[NoteSnapshots.s3Key],
                    seqUpTo = it[NoteSnapshots.seqUpTo],
                )
            }
    }

    fun findById(snapshotId: UUID): NoteSnapshotRow? = transaction {
        NoteSnapshots.selectAll()
            .where { NoteSnapshots.id eq snapshotId }
            .firstOrNull()
            ?.let {
                NoteSnapshotRow(
                    id      = it[NoteSnapshots.id],
                    noteId  = it[NoteSnapshots.noteId],
                    s3Key   = it[NoteSnapshots.s3Key],
                    seqUpTo = it[NoteSnapshots.seqUpTo],
                )
            }
    }
}
