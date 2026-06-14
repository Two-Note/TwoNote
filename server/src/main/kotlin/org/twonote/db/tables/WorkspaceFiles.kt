package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.kotlin.datetime.timestampWithTimeZone

object WorkspaceFiles : Table("workspace_files") {
    val id          = uuid("id").autoGenerate()
    val workspaceId = uuid("workspace_id").references(Workspaces.id)
    val path        = text("path")
    val s3Key       = text("s3_key")
    val contentHash = text("content_hash").nullable()
    val createdAt   = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}
