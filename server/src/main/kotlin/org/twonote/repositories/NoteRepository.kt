package org.twonote.repositories

import io.ktor.server.plugins.NotFoundException
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.twonote.db.tables.Notes
import org.twonote.db.tables.WorkspaceMembers
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Thrown when the authenticated user lacks access to a note's or workspace's resource. */
class AccessDeniedException(message: String = "Forbidden") : Exception(message)

/** Thrown when a resource creation conflicts with existing state (mapped to HTTP 409). */
class ConflictException(message: String) : Exception(message)

/** Persistent note metadata mapped from `notes`. */
data class NoteRow(
    val id: UUID,
    val workspaceId: UUID,
    val path: String,
    val deletedAt: OffsetDateTime?,
)

/** Repository for note registration, listing, soft deletion, and access checks. */
interface NoteRepository {
    /**
     * Registers a note at ([workspaceId], [path]).
     *
     * If a soft-deleted row already exists at that `(workspaceId, path)`, it is restored
     * rather than inserting a duplicate row.
     */
    fun register(workspaceId: UUID, path: String): NoteRow

    /** Marks [noteId] as soft-deleted. */
    fun softDelete(noteId: UUID)

    /** Lists all notes (including soft-deleted ones) in [workspaceId]. */
    fun listByWorkspace(workspaceId: UUID): List<NoteRow>

    /** Finds a note by [noteId], or returns `null` if absent. */
    fun findById(noteId: UUID): NoteRow?

    /**
     * Verifies that [noteId] exists and [userId] is a member of its workspace.
     *
     * @throws NotFoundException if the note does not exist.
     * @throws AccessDeniedException if [userId] is not a member of the note's workspace.
     */
    fun assertAccess(noteId: UUID, userId: UUID): NoteRow
}

/** Exposed/PostgreSQL implementation of [NoteRepository]. */
class ExposedNoteRepository : NoteRepository {

    override fun register(workspaceId: UUID, path: String): NoteRow = transaction {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val id = UUID.randomUUID()
        val inserted = Notes.insertIgnore {
            it[Notes.id]          = id
            it[Notes.workspaceId] = workspaceId
            it[Notes.path]        = path
            it[Notes.createdAt]   = now
            it[Notes.updatedAt]   = now
        }
        if (inserted.insertedCount == 0) {
            Notes.update({ (Notes.workspaceId eq workspaceId) and (Notes.path eq path) }) {
                it[Notes.deletedAt] = null
                it[Notes.updatedAt] = now
            }
        }
        Notes.selectAll()
            .where { (Notes.workspaceId eq workspaceId) and (Notes.path eq path) }
            .first()
            .let {
                NoteRow(
                    id          = it[Notes.id],
                    workspaceId = it[Notes.workspaceId],
                    path        = it[Notes.path],
                    deletedAt   = it[Notes.deletedAt],
                )
            }
    }

    override fun softDelete(noteId: UUID) {
        transaction {
            val now = OffsetDateTime.now(ZoneOffset.UTC)
            Notes.update({ Notes.id eq noteId }) {
                it[Notes.deletedAt] = now
                it[Notes.updatedAt] = now
            }
        }
    }

    override fun listByWorkspace(workspaceId: UUID): List<NoteRow> = transaction {
        Notes.selectAll()
            .where { Notes.workspaceId eq workspaceId }
            .map { NoteRow(it[Notes.id], it[Notes.workspaceId], it[Notes.path], it[Notes.deletedAt]) }
    }

    override fun findById(noteId: UUID): NoteRow? = transaction {
        Notes.selectAll()
            .where { Notes.id eq noteId }
            .firstOrNull()
            ?.let { NoteRow(it[Notes.id], it[Notes.workspaceId], it[Notes.path], it[Notes.deletedAt]) }
    }

    override fun assertAccess(noteId: UUID, userId: UUID): NoteRow = transaction {
        val note = Notes.selectAll()
            .where { Notes.id eq noteId }
            .firstOrNull()
            ?.let { NoteRow(it[Notes.id], it[Notes.workspaceId], it[Notes.path], it[Notes.deletedAt]) }
            ?: throw NotFoundException("Note not found")

        val isMember = WorkspaceMembers.selectAll()
            .where {
                (WorkspaceMembers.workspaceId eq note.workspaceId) and
                (WorkspaceMembers.userId eq userId)
            }
            .count() > 0
        if (!isMember) throw AccessDeniedException()
        note
    }
}
