package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.kotlin.datetime.timestampWithTimeZone

object Workspaces : Table("workspaces") {
    val id        = uuid("id").autoGenerate()
    val ownerId   = uuid("owner_id").references(Users.id)
    val name      = text("name")
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}
