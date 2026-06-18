package org.twonote.repositories

import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.twonote.db.tables.WorkspaceFiles
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

data class WorkspaceFileRow(
    val id: UUID,
    val workspaceId: UUID,
    val path: String,
    val s3Key: String,
    val contentHash: String?,
)

object WorkspaceFileRepository {

    /**
     * Upsert a file record.
     *
     * - If the (workspaceId, path) pair already exists: updates [contentHash] and returns the
     *   existing row (keeping the original id / s3Key so the same S3 object is overwritten).
     * - If it doesn't exist: inserts a new row using the caller-supplied [id] so the S3 key can
     *   embed it before this call.
     */
    fun upsertFile(
        id: UUID,
        workspaceId: UUID,
        path: String,
        s3Key: String,
        contentHash: String?,
    ): WorkspaceFileRow = transaction {
        val existing = WorkspaceFiles.selectAll()
            .where { (WorkspaceFiles.workspaceId eq workspaceId) and (WorkspaceFiles.path eq path) }
            .firstOrNull()

        if (existing != null) {
            WorkspaceFiles.update({
                (WorkspaceFiles.workspaceId eq workspaceId) and (WorkspaceFiles.path eq path)
            }) {
                it[WorkspaceFiles.contentHash] = contentHash
            }
            WorkspaceFileRow(
                id          = existing[WorkspaceFiles.id],
                workspaceId = workspaceId,
                path        = path,
                s3Key       = existing[WorkspaceFiles.s3Key],
                contentHash = contentHash,
            )
        } else {
            WorkspaceFiles.insert {
                it[WorkspaceFiles.id]          = id
                it[WorkspaceFiles.workspaceId] = workspaceId
                it[WorkspaceFiles.path]        = path
                it[WorkspaceFiles.s3Key]       = s3Key
                it[WorkspaceFiles.contentHash] = contentHash
                it[WorkspaceFiles.createdAt]   = OffsetDateTime.now(ZoneOffset.UTC)
            }
            WorkspaceFileRow(
                id          = id,
                workspaceId = workspaceId,
                path        = path,
                s3Key       = s3Key,
                contentHash = contentHash,
            )
        }
    }

    fun findByPath(workspaceId: UUID, path: String): WorkspaceFileRow? = transaction {
        WorkspaceFiles.selectAll()
            .where { (WorkspaceFiles.workspaceId eq workspaceId) and (WorkspaceFiles.path eq path) }
            .firstOrNull()
            ?.let { row ->
                WorkspaceFileRow(
                    id          = row[WorkspaceFiles.id],
                    workspaceId = row[WorkspaceFiles.workspaceId],
                    path        = row[WorkspaceFiles.path],
                    s3Key       = row[WorkspaceFiles.s3Key],
                    contentHash = row[WorkspaceFiles.contentHash],
                )
            }
    }

    fun listByWorkspace(workspaceId: UUID): List<WorkspaceFileRow> = transaction {
        WorkspaceFiles.selectAll()
            .where { WorkspaceFiles.workspaceId eq workspaceId }
            .map { row ->
                WorkspaceFileRow(
                    id          = row[WorkspaceFiles.id],
                    workspaceId = row[WorkspaceFiles.workspaceId],
                    path        = row[WorkspaceFiles.path],
                    s3Key       = row[WorkspaceFiles.s3Key],
                    contentHash = row[WorkspaceFiles.contentHash],
                )
            }
    }

    /** Hard-delete a file record by fileId, scoped to workspaceId for safety. */
    fun deleteByFileId(workspaceId: UUID, fileId: UUID) = transaction {
        WorkspaceFiles.deleteWhere {
            (WorkspaceFiles.id eq fileId) and (WorkspaceFiles.workspaceId eq workspaceId)
        }
    }
}
