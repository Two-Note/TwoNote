package org.twonote.repositories

import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import org.jetbrains.exposed.sql.transactions.transaction
import org.twonote.db.tables.UserKeys
import org.twonote.sync.api.UploadKeysRequest
import org.twonote.sync.api.UserKeysResponse
import java.util.Base64
import java.util.UUID

data class UserKeyRow(
    val userId: UUID,
    val publicKey: ByteArray,
    val encryptedPrivateKey: ByteArray,
    val kdfSalt: ByteArray,
    val kdfIterations: Int,
    val recoveryEncryptedPrivateKey: ByteArray,
    val recoveryKdfSalt: ByteArray,
)

object UserKeyRepository {

    fun insert(userId: UUID, req: UploadKeysRequest) = transaction {
        UserKeys.insert {
            it[UserKeys.userId]                      = userId
            it[UserKeys.publicKey]                   = Base64.getDecoder().decode(req.publicKey)
            it[UserKeys.encryptedPrivateKey]         = Base64.getDecoder().decode(req.encryptedPrivateKey)
            it[UserKeys.kdfSalt]                     = Base64.getDecoder().decode(req.kdfSalt)
            it[UserKeys.kdfIterations]               = req.kdfIterations
            it[UserKeys.recoveryEncryptedPrivateKey] = Base64.getDecoder().decode(req.recoveryEncryptedPrivateKey)
            it[UserKeys.recoveryKdfSalt]             = Base64.getDecoder().decode(req.recoveryKdfSalt)
        }
    }

    fun update(userId: UUID, req: UploadKeysRequest) = transaction {
        UserKeys.update({ UserKeys.userId eq userId }) {
            it[UserKeys.publicKey]                   = Base64.getDecoder().decode(req.publicKey)
            it[UserKeys.encryptedPrivateKey]         = Base64.getDecoder().decode(req.encryptedPrivateKey)
            it[UserKeys.kdfSalt]                     = Base64.getDecoder().decode(req.kdfSalt)
            it[UserKeys.kdfIterations]               = req.kdfIterations
            it[UserKeys.recoveryEncryptedPrivateKey] = Base64.getDecoder().decode(req.recoveryEncryptedPrivateKey)
            it[UserKeys.recoveryKdfSalt]             = Base64.getDecoder().decode(req.recoveryKdfSalt)
        }
    }

    fun findByUserId(userId: UUID): UserKeyRow? = transaction {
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

    fun findPublicKeyByUserId(userId: UUID): ByteArray? = transaction {
        UserKeys.selectAll()
            .where { UserKeys.userId eq userId }
            .firstOrNull()
            ?.get(UserKeys.publicKey)
    }
}

fun UserKeyRow.toResponse(): UserKeysResponse {
    val enc = Base64.getEncoder()
    return UserKeysResponse(
        publicKey                   = enc.encodeToString(publicKey),
        encryptedPrivateKey         = enc.encodeToString(encryptedPrivateKey),
        kdfSalt                     = enc.encodeToString(kdfSalt),
        kdfIterations               = kdfIterations,
        recoveryEncryptedPrivateKey = enc.encodeToString(recoveryEncryptedPrivateKey),
        recoveryKdfSalt             = enc.encodeToString(recoveryKdfSalt),
    )
}
