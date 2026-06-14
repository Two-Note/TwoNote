package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.kotlin.datetime.timestampWithTimeZone

object Notes : Table("notes") {
    val id          = uuid("id").autoGenerate()
    val workspaceId = uuid("workspace_id").references(Workspaces.id)
    val path        = text("path")
    val createdAt   = timestampWithTimeZone("created_at")
    val updatedAt   = timestampWithTimeZone("updated_at")
    val deletedAt   = timestampWithTimeZone("deleted_at").nullable()

    override val primaryKey = PrimaryKey(id)

    init {
        uniqueIndex(workspaceId, path)
    }
}
