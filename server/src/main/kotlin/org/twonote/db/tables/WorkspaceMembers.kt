package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table

object WorkspaceMembers : Table("workspace_members") {
    val workspaceId = uuid("workspace_id").references(Workspaces.id)
    val userId      = uuid("user_id").references(Users.id)
    val role        = text("role").default("member")

    override val primaryKey = PrimaryKey(workspaceId, userId)
}
