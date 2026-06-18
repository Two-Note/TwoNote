package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.kotlin.datetime.timestampWithTimeZone

object NoteUpdates : Table("note_updates") {
    val id         = uuid("id").autoGenerate()
    val noteId     = uuid("note_id").references(Notes.id)
    val deviceId   = text("device_id")
    val seq        = long("seq")
    val nonce      = binary("nonce")
    val ciphertext = binary("ciphertext")
    val createdAt  = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}
