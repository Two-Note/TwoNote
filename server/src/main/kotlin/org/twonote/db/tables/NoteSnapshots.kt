package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.kotlin.datetime.timestampWithTimeZone

/**
 * Exposed table mapping for `note_snapshots`.
 *
 * Rows are created in an unconfirmed state (`confirmedAt = null`) during
 * `POST /notes/{noteId}/snapshot/prepare` and finalized on `/snapshot/confirm`.
 */
object NoteSnapshots : Table("note_snapshots") {
    val id          = uuid("id").autoGenerate()
    val noteId      = uuid("note_id").references(Notes.id)
    val s3Key       = text("s3_key")
    val seqUpTo     = long("seq_up_to")
    val createdAt   = timestampWithTimeZone("created_at")
    val confirmedAt = timestampWithTimeZone("confirmed_at").nullable()

    override val primaryKey = PrimaryKey(id)
}
