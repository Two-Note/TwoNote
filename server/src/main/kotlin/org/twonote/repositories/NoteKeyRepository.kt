package org.twonote.repositories

import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.upsert
import org.twonote.db.tables.NoteKeys
import java.util.UUID

/** Repository for per-user RSA-wrapped note AES keys (`note_keys`). */
interface NoteKeyRepository {
    /** Inserts or updates [encryptedKey] for ([noteId], [userId]). */
    fun upsert(noteId: UUID, userId: UUID, encryptedKey: ByteArray)

    /** Returns the RSA-wrapped note key for ([noteId], [userId]), or `null` if absent. */
    fun findKey(noteId: UUID, userId: UUID): ByteArray?

    /** Returns `true` if [userId] has an encrypted key stored for [noteId]. */
    fun hasKey(noteId: UUID, userId: UUID): Boolean = findKey(noteId, userId) != null
}

/** Exposed/PostgreSQL implementation of [NoteKeyRepository]. */
class ExposedNoteKeyRepository : NoteKeyRepository {

    override fun upsert(noteId: UUID, userId: UUID, encryptedKey: ByteArray) {
        transaction {
            NoteKeys.upsert(NoteKeys.noteId, NoteKeys.userId) {
                it[NoteKeys.noteId]       = noteId
                it[NoteKeys.userId]       = userId
                it[NoteKeys.encryptedKey] = encryptedKey
            }
        }
    }

    override fun findKey(noteId: UUID, userId: UUID): ByteArray? = transaction {
        NoteKeys.selectAll()
            .where { (NoteKeys.noteId eq noteId) and (NoteKeys.userId eq userId) }
            .firstOrNull()
            ?.get(NoteKeys.encryptedKey)
    }
}
