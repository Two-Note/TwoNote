package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.kotlin.datetime.timestampWithTimeZone

object Users : Table("users") {
    val id        = uuid("id").autoGenerate()
    val oidcSub   = text("oidc_sub").uniqueIndex()
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}
