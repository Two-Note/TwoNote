package org.twonote.repositories

import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.twonote.db.tables.NoteKeys
import java.util.Base64
import java.util.UUID

object NoteKeyRepository {

    fun upsert(noteId: UUID, userId: UUID, encryptedKey: ByteArray) = transaction {
        val existing = NoteKeys.selectAll()
            .where { (NoteKeys.noteId eq noteId) and (NoteKeys.userId eq userId) }
            .firstOrNull()

        if (existing == null) {
            NoteKeys.insert {
                it[NoteKeys.noteId]       = noteId
                it[NoteKeys.userId]       = userId
                it[NoteKeys.encryptedKey] = encryptedKey
            }
        } else {
            NoteKeys.update({
                (NoteKeys.noteId eq noteId) and (NoteKeys.userId eq userId)
            }) {
                it[NoteKeys.encryptedKey] = encryptedKey
            }
        }
    }

    fun findKey(noteId: UUID, userId: UUID): ByteArray? = transaction {
        NoteKeys.selectAll()
            .where { (NoteKeys.noteId eq noteId) and (NoteKeys.userId eq userId) }
            .firstOrNull()
            ?.get(NoteKeys.encryptedKey)
    }

    fun hasKey(noteId: UUID, userId: UUID): Boolean =
        findKey(noteId, userId) != null
}
