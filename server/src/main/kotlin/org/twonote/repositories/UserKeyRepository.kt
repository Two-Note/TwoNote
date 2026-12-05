package org.twonote.repositories

import org.jetbrains.exposed.exceptions.ExposedSQLException
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.twonote.db.tables.UserKeys
import java.util.UUID

/**
 * Decoded E2EE user keypair bundle stored in `user_keys`.
 *
 * All byte arrays contain raw DER/ciphertext/salt bytes (never base64).
 */
data class UserKeyRow(
    val userId: UUID,
    val publicKey: ByteArray,
    val encryptedPrivateKey: ByteArray,
    val kdfSalt: ByteArray,
    val kdfIterations: Int,
    val recoveryEncryptedPrivateKey: ByteArray,
    val recoveryKdfSalt: ByteArray,
)

/** Repository for storing and retrieving user E2EE keypair blobs. */
interface UserKeyRepository {
    /** Inserts a new keypair bundle for [keys.userId]. */
    fun insert(keys: UserKeyRow)

    /** Updates an existing keypair bundle; returns `true` if a row was updated. */
    fun update(keys: UserKeyRow): Boolean

    /** Returns the full keypair bundle for [userId], or `null` if not yet uploaded. */
    fun findByUserId(userId: UUID): UserKeyRow?

    /** Returns only the DER-encoded RSA public key for [userId], or `null` if absent. */
    fun findPublicKeyByUserId(userId: UUID): ByteArray?
}

/** Exposed/PostgreSQL implementation of [UserKeyRepository]. */
class ExposedUserKeyRepository : UserKeyRepository {

    override fun insert(keys: UserKeyRow) {
        try {
            transaction {
                UserKeys.insert {
                    it[UserKeys.userId]                      = keys.userId
                    it[UserKeys.publicKey]                   = keys.publicKey
                    it[UserKeys.encryptedPrivateKey]         = keys.encryptedPrivateKey
                    it[UserKeys.kdfSalt]                     = keys.kdfSalt
                    it[UserKeys.kdfIterations]               = keys.kdfIterations
                    it[UserKeys.recoveryEncryptedPrivateKey] = keys.recoveryEncryptedPrivateKey
                    it[UserKeys.recoveryKdfSalt]             = keys.recoveryKdfSalt
                }
            }
        } catch (_: ExposedSQLException) {
            throw ConflictException("Keys already exist — use PUT to update")
        }
    }

    override fun update(keys: UserKeyRow): Boolean = transaction {
        UserKeys.update({ UserKeys.userId eq keys.userId }) {
            it[UserKeys.publicKey]                   = keys.publicKey
            it[UserKeys.encryptedPrivateKey]         = keys.encryptedPrivateKey
            it[UserKeys.kdfSalt]                     = keys.kdfSalt
            it[UserKeys.kdfIterations]               = keys.kdfIterations
            it[UserKeys.recoveryEncryptedPrivateKey] = keys.recoveryEncryptedPrivateKey
            it[UserKeys.recoveryKdfSalt]             = keys.recoveryKdfSalt
        } > 0
    }

    override fun findByUserId(userId: UUID): UserKeyRow? = transaction {
        UserKeys.selectAll()
            .where { UserKeys.userId eq userId }
            .firstOrNull()
            ?.let {
                UserKeyRow(
                    userId                      = it[UserKeys.userId],
                    publicKey                   = it[UserKeys.publicKey],
                    encryptedPrivateKey         = it[UserKeys.encryptedPrivateKey],
                    kdfSalt                     = it[UserKeys.kdfSalt],
                    kdfIterations               = it[UserKeys.kdfIterations],
                    recoveryEncryptedPrivateKey = it[UserKeys.recoveryEncryptedPrivateKey],
                    recoveryKdfSalt             = it[UserKeys.recoveryKdfSalt],
                )
            }
    }

    override fun findPublicKeyByUserId(userId: UUID): ByteArray? = transaction {
        UserKeys.selectAll()
            .where { UserKeys.userId eq userId }
            .firstOrNull()
            ?.get(UserKeys.publicKey)
    }
}
