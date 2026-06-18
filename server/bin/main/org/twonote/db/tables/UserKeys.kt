package org.twonote.db.tables

import org.jetbrains.exposed.sql.Table

object UserKeys : Table("user_keys") {
    val userId                      = uuid("user_id").references(Users.id)
    val publicKey                   = binary("public_key")
    val encryptedPrivateKey         = binary("encrypted_private_key")
    val kdfSalt                     = binary("kdf_salt")
    val kdfIterations               = integer("kdf_iterations").default(600_000)
    val recoveryEncryptedPrivateKey = binary("recovery_encrypted_private_key")
    val recoveryKdfSalt             = binary("recovery_kdf_salt")

    override val primaryKey = PrimaryKey(userId)
}
