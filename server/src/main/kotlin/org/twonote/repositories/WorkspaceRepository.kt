package org.twonote.repositories

import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.twonote.db.tables.WorkspaceMembers
import org.twonote.db.tables.Workspaces
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Persistent workspace record mapped from `workspaces`. */
data class WorkspaceRow(val id: UUID, val ownerId: UUID, val name: String)

/** Repository for workspaces and workspace membership checks. */
interface WorkspaceRepository {
    /** Creates a new workspace owned by [ownerId] and adds the owner to `workspace_members`. */
    fun create(ownerId: UUID, name: String): WorkspaceRow

    /** Lists all workspaces where [userId] is a member. */
    fun listForUser(userId: UUID): List<WorkspaceRow>

    /** Returns `true` if [userId] is a member of [workspaceId]. */
    fun isMember(workspaceId: UUID, userId: UUID): Boolean
}

/** Exposed/PostgreSQL implementation of [WorkspaceRepository]. */
class ExposedWorkspaceRepository : WorkspaceRepository {

    override fun create(ownerId: UUID, name: String): WorkspaceRow = transaction {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val id = UUID.randomUUID()
        Workspaces.insert {
            it[Workspaces.id]        = id
            it[Workspaces.ownerId]   = ownerId
            it[Workspaces.name]      = name
            it[Workspaces.createdAt] = now
        }
        WorkspaceMembers.insert {
            it[WorkspaceMembers.workspaceId] = id
            it[WorkspaceMembers.userId]      = ownerId
            it[WorkspaceMembers.role]        = "owner"
        }
        WorkspaceRow(id, ownerId, name)
    }

    override fun listForUser(userId: UUID): List<WorkspaceRow> = transaction {
        (Workspaces innerJoin WorkspaceMembers)
            .selectAll()
            .where { WorkspaceMembers.userId eq userId }
            .map { WorkspaceRow(it[Workspaces.id], it[Workspaces.ownerId], it[Workspaces.name]) }
    }

    override fun isMember(workspaceId: UUID, userId: UUID): Boolean = transaction {
        WorkspaceMembers.selectAll()
            .where { (WorkspaceMembers.workspaceId eq workspaceId) and (WorkspaceMembers.userId eq userId) }
            .count() > 0
    }
}
