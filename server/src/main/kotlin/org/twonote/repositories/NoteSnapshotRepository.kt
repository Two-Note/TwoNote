package org.twonote.repositories

import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.neq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.twonote.db.tables.NoteSnapshots
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Persistent snapshot metadata mapped from `note_snapshots`. */
data class NoteSnapshotRow(
    val id: UUID,
    val noteId: UUID,
    val s3Key: String,
    val seqUpTo: Long,
    val confirmedAt: OffsetDateTime? = null,
)

/** Repository for S3-backed CRDT snapshot metadata (`note_snapshots`). */
interface NoteSnapshotRepository {
    /** Creates an unconfirmed snapshot row with a caller-supplied [id] and [s3Key]. */
    fun createWithId(id: UUID, noteId: UUID, s3Key: String)

    /**
     * Marks [snapshotId] (scoped to [noteId]) as confirmed with [seqUpTo].
     * Returns `true` if a matching snapshot row was updated.
     */
    fun confirm(noteId: UUID, snapshotId: UUID, seqUpTo: Long): Boolean

    /** Returns the latest confirmed snapshot for [noteId], or `null` if none is confirmed. */
    fun findLatest(noteId: UUID): NoteSnapshotRow?

    /** Finds a snapshot row by [snapshotId], or returns `null` if absent. */
    fun findById(snapshotId: UUID): NoteSnapshotRow?

    /**
     * Deletes all snapshot rows for [noteId] other than [keepSnapshotId] and
     * returns their S3 keys for best-effort object storage cleanup.
     */
    fun deleteOlderSnapshots(noteId: UUID, keepSnapshotId: UUID): List<String>
}

/** Exposed/PostgreSQL implementation of [NoteSnapshotRepository]. */
class ExposedNoteSnapshotRepository : NoteSnapshotRepository {

    override fun createWithId(id: UUID, noteId: UUID, s3Key: String) {
        transaction {
            val now = OffsetDateTime.now(ZoneOffset.UTC)
            NoteSnapshots.insert {
                it[NoteSnapshots.id]          = id
                it[NoteSnapshots.noteId]      = noteId
                it[NoteSnapshots.s3Key]       = s3Key
                it[NoteSnapshots.seqUpTo]     = 0L
                it[NoteSnapshots.createdAt]   = now
                it[NoteSnapshots.confirmedAt] = null
            }
        }
    }

    override fun confirm(noteId: UUID, snapshotId: UUID, seqUpTo: Long): Boolean = transaction {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val updated = NoteSnapshots.update({
            (NoteSnapshots.id eq snapshotId) and (NoteSnapshots.noteId eq noteId)
        }) {
            it[NoteSnapshots.seqUpTo]     = seqUpTo
            it[NoteSnapshots.confirmedAt] = now
        }
        updated > 0
    }

    override fun findLatest(noteId: UUID): NoteSnapshotRow? = transaction {
        NoteSnapshots.selectAll()
            .where { (NoteSnapshots.noteId eq noteId) and NoteSnapshots.confirmedAt.isNotNull() }
            .orderBy(
                NoteSnapshots.seqUpTo to SortOrder.DESC,
                NoteSnapshots.confirmedAt to SortOrder.DESC,
            )
            .firstOrNull()
            ?.let {
                NoteSnapshotRow(
                    id          = it[NoteSnapshots.id],
                    noteId      = it[NoteSnapshots.noteId],
                    s3Key       = it[NoteSnapshots.s3Key],
                    seqUpTo     = it[NoteSnapshots.seqUpTo],
                    confirmedAt = it[NoteSnapshots.confirmedAt],
                )
            }
    }

    override fun findById(snapshotId: UUID): NoteSnapshotRow? = transaction {
        NoteSnapshots.selectAll()
            .where { NoteSnapshots.id eq snapshotId }
            .firstOrNull()
            ?.let {
                NoteSnapshotRow(
                    id          = it[NoteSnapshots.id],
                    noteId      = it[NoteSnapshots.noteId],
                    s3Key       = it[NoteSnapshots.s3Key],
                    seqUpTo     = it[NoteSnapshots.seqUpTo],
                    confirmedAt = it[NoteSnapshots.confirmedAt],
                )
            }
    }

    override fun deleteOlderSnapshots(noteId: UUID, keepSnapshotId: UUID): List<String> = transaction {
        val keys = NoteSnapshots.selectAll()
            .where { (NoteSnapshots.noteId eq noteId) and (NoteSnapshots.id neq keepSnapshotId) }
            .map { it[NoteSnapshots.s3Key] }
        if (keys.isNotEmpty()) {
            NoteSnapshots.deleteWhere {
                (NoteSnapshots.noteId eq noteId) and (NoteSnapshots.id neq keepSnapshotId)
            }
        }
        keys
    }
}
