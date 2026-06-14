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

data class WorkspaceRow(val id: UUID, val ownerId: UUID, val name: String)

object WorkspaceRepository {

    fun create(ownerId: UUID, name: String): WorkspaceRow = transaction {
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val id = UUID.randomUUID()
        Workspaces.insert {
            it[Workspaces.id]        = id
            it[Workspaces.ownerId]   = ownerId
            it[Workspaces.name]      = name
            it[Workspaces.createdAt] = now
        }
        // auto-add owner as member
        WorkspaceMembers.insert {
            it[WorkspaceMembers.workspaceId] = id
            it[WorkspaceMembers.userId]      = ownerId
            it[WorkspaceMembers.role]        = "owner"
        }
        WorkspaceRow(id, ownerId, name)
    }

    fun listForUser(userId: UUID): List<WorkspaceRow> = transaction {
        (Workspaces innerJoin WorkspaceMembers)
            .selectAll()
            .where { WorkspaceMembers.userId eq userId }
            .map { WorkspaceRow(it[Workspaces.id], it[Workspaces.ownerId], it[Workspaces.name]) }
    }

    fun isMember(workspaceId: UUID, userId: UUID): Boolean = transaction {
        WorkspaceMembers.selectAll()
            .where { (WorkspaceMembers.workspaceId eq workspaceId) and (WorkspaceMembers.userId eq userId) }
            .count() > 0
    }
}
