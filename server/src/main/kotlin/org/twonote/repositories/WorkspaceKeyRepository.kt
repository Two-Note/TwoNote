package org.twonote.repositories

import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.upsert
import org.twonote.db.tables.WorkspaceKeys
import java.util.UUID

/** Repository for per-user RSA-wrapped workspace AES keys (`workspace_keys`). */
interface WorkspaceKeyRepository {
    /** Inserts or updates [encryptedKey] for ([workspaceId], [userId]). */
    fun upsert(workspaceId: UUID, userId: UUID, encryptedKey: ByteArray)

    /** Returns the RSA-wrapped workspace key for ([workspaceId], [userId]), or `null` if absent. */
    fun findKey(workspaceId: UUID, userId: UUID): ByteArray?
}

/** Exposed/PostgreSQL implementation of [WorkspaceKeyRepository]. */
class ExposedWorkspaceKeyRepository : WorkspaceKeyRepository {

    override fun upsert(workspaceId: UUID, userId: UUID, encryptedKey: ByteArray) {
        transaction {
            WorkspaceKeys.upsert(WorkspaceKeys.workspaceId, WorkspaceKeys.userId) {
                it[WorkspaceKeys.workspaceId]  = workspaceId
                it[WorkspaceKeys.userId]       = userId
                it[WorkspaceKeys.encryptedKey] = encryptedKey
            }
        }
    }

    override fun findKey(workspaceId: UUID, userId: UUID): ByteArray? = transaction {
        WorkspaceKeys.selectAll()
            .where { (WorkspaceKeys.workspaceId eq workspaceId) and (WorkspaceKeys.userId eq userId) }
            .firstOrNull()
            ?.get(WorkspaceKeys.encryptedKey)
    }
}
