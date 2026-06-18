package org.twonote.repositories

import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.twonote.db.tables.WorkspaceKeys
import java.util.UUID

object WorkspaceKeyRepository {

    fun upsert(workspaceId: UUID, userId: UUID, encryptedKey: ByteArray) = transaction {
        val existing = WorkspaceKeys.selectAll()
            .where { (WorkspaceKeys.workspaceId eq workspaceId) and (WorkspaceKeys.userId eq userId) }
            .firstOrNull()

        if (existing == null) {
            WorkspaceKeys.insert {
                it[WorkspaceKeys.workspaceId]  = workspaceId
                it[WorkspaceKeys.userId]       = userId
                it[WorkspaceKeys.encryptedKey] = encryptedKey
            }
        } else {
            WorkspaceKeys.update({
                (WorkspaceKeys.workspaceId eq workspaceId) and (WorkspaceKeys.userId eq userId)
            }) {
                it[WorkspaceKeys.encryptedKey] = encryptedKey
            }
        }
    }

    fun findKey(workspaceId: UUID, userId: UUID): ByteArray? = transaction {
        WorkspaceKeys.selectAll()
            .where { (WorkspaceKeys.workspaceId eq workspaceId) and (WorkspaceKeys.userId eq userId) }
            .firstOrNull()
            ?.get(WorkspaceKeys.encryptedKey)
    }
}
