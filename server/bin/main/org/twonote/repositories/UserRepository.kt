package org.twonote.repositories

import kotlinx.datetime.Clock
import kotlinx.datetime.toJavaInstant
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.select
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.twonote.db.tables.Users
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

data class UserRow(val id: UUID, val oidcSub: String)

object UserRepository {

    /** Returns the existing user or creates a new one for the given OIDC subject. */
    fun findOrCreateByOidcSub(sub: String): UserRow = transaction {
        Users.selectAll()
            .where { Users.oidcSub eq sub }
            .firstOrNull()
            ?.let { UserRow(it[Users.id], it[Users.oidcSub]) }
            ?: run {
                val now = OffsetDateTime.now(ZoneOffset.UTC)
                Users.insert {
                    it[oidcSub]   = sub
                    it[createdAt] = now
                }
                Users.selectAll()
                    .where { Users.oidcSub eq sub }
                    .first()
                    .let { UserRow(it[Users.id], it[Users.oidcSub]) }
            }
    }

    fun findById(id: UUID): UserRow? = transaction {
        Users.selectAll()
            .where { Users.id eq id }
            .firstOrNull()
            ?.let { UserRow(it[Users.id], it[Users.oidcSub]) }
    }
}
