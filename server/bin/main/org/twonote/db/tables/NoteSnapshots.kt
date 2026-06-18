package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.kotlin.datetime.timestampWithTimeZone

object NoteSnapshots : Table("note_snapshots") {
    val id        = uuid("id").autoGenerate()
    val noteId    = uuid("note_id").references(Notes.id)
    val s3Key     = text("s3_key")
    val seqUpTo   = long("seq_up_to")
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}
