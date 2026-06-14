package org.twonote.repositories

import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.NotFoundException
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.twonote.db.tables.Notes
import org.twonote.db.tables.WorkspaceMembers
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Thrown when the authenticated user lacks access to a note's workspace. */
class AccessDeniedException(message: String = "Forbidden") : Exception(message)

data class NoteRow(
    val id: UUID,
    val workspaceId: UUID,
    val path: String,
    val deletedAt: OffsetDateTime?
)

object NoteRepository {

    fun register(workspaceId: UUID, path: String): NoteRow = transaction {
        val now = OffsetDateTime.now(ZoneOffset.UTC)

        // If a soft-deleted row already exists at (workspaceId, path), restore it
        // rather than inserting a new row (which would violate the unique constraint).
        val existing = Notes.selectAll()
            .where { (Notes.workspaceId eq workspaceId) and (Notes.path eq path) }
            .firstOrNull()

        if (existing != null) {
            val existingId = existing[Notes.id]
            Notes.update({ Notes.id eq existingId }) {
                it[Notes.deletedAt] = null
                it[Notes.updatedAt] = now
            }
            return@transaction NoteRow(existingId, workspaceId, path, null)
        }

        val id = UUID.randomUUID()
        Notes.insert {
            it[Notes.id]          = id
            it[Notes.workspaceId] = workspaceId
            it[Notes.path]        = path
            it[Notes.createdAt]   = now
            it[Notes.updatedAt]   = now
        }
        NoteRow(id, workspaceId, path, null)
    }

    fun softDelete(noteId: UUID) = transaction {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        Notes.update({ Notes.id eq noteId }) {
            it[Notes.deletedAt] = now
            it[Notes.updatedAt] = now
        }
    }

    fun listByWorkspace(workspaceId: UUID): List<NoteRow> = transaction {
        Notes.selectAll()
            .where { Notes.workspaceId eq workspaceId }
            .map { NoteRow(it[Notes.id], it[Notes.workspaceId], it[Notes.path], it[Notes.deletedAt]) }
    }

    fun findById(noteId: UUID): NoteRow? = transaction {
        Notes.selectAll()
            .where { Notes.id eq noteId }
            .firstOrNull()
            ?.let { NoteRow(it[Notes.id], it[Notes.workspaceId], it[Notes.path], it[Notes.deletedAt]) }
    }

    /**
     * Throws [NotFoundException] (404) if the note doesn't exist, or
     * [AccessDeniedException] (403) if [userId] is not a workspace member.
     */
    fun assertAccess(noteId: UUID, userId: UUID) = transaction {
        val note = findById(noteId) ?: throw NotFoundException("Note not found")
        val isMember = WorkspaceMembers.selectAll()
            .where {
                (WorkspaceMembers.workspaceId eq note.workspaceId) and
                (WorkspaceMembers.userId eq userId)
            }
            .count() > 0
        if (!isMember) throw AccessDeniedException()
    }
}
