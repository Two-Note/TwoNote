package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table

object NoteKeys : Table("note_keys") {
    val noteId       = uuid("note_id").references(Notes.id)
    val userId       = uuid("user_id").references(Users.id)
    val encryptedKey = binary("encrypted_key")

    override val primaryKey = PrimaryKey(noteId, userId)
}
