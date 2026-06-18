package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table

object WorkspaceKeys : Table("workspace_keys") {
    val workspaceId  = uuid("workspace_id").references(Workspaces.id)
    val userId       = uuid("user_id").references(Users.id)
    val encryptedKey = binary("encrypted_key")

    override val primaryKey = PrimaryKey(workspaceId, userId)
}
