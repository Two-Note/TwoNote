package org.twonote.repositories

import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.twonote.db.tables.Users
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Persistent user record mapped from `users`. */
data class UserRow(val id: UUID, val oidcSub: String)

/** Repository for managing authenticated OIDC users. */
interface UserRepository {
    /** Returns the existing user or creates a new one for the given OIDC subject [sub]. */
    fun findOrCreateByOidcSub(sub: String): UserRow

    /** Finds a user by internal [id], or returns `null` if absent. */
    fun findById(id: UUID): UserRow?
}

/** Exposed/PostgreSQL implementation of [UserRepository]. */
class ExposedUserRepository : UserRepository {

    override fun findOrCreateByOidcSub(sub: String): UserRow = transaction {
        Users.insertIgnore {
            it[oidcSub]   = sub
            it[createdAt] = OffsetDateTime.now(ZoneOffset.UTC)
        }
        Users.selectAll()
            .where { Users.oidcSub eq sub }
            .first()
            .let { UserRow(it[Users.id], it[Users.oidcSub]) }
    }

    override fun findById(id: UUID): UserRow? = transaction {
        Users.selectAll()
            .where { Users.id eq id }
            .firstOrNull()
            ?.let { UserRow(it[Users.id], it[Users.oidcSub]) }
    }
}
