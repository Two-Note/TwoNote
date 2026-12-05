package org.twonote.repositories

import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.twonote.db.tables.WorkspaceFiles
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Persistent binary workspace file metadata mapped from `workspace_files`. */
data class WorkspaceFileRow(
    val id: UUID,
    val workspaceId: UUID,
    val path: String,
    val s3Key: String,
    val contentHash: String?,
)

/** Repository for binary workspace file metadata (`workspace_files`). */
interface WorkspaceFileRepository {
    /**
     * Upserts a file record for ([workspaceId], [path]).
     *
     * If the pair already exists, updates [contentHash] and returns the existing row
     * (preserving its `id` and `s3Key` so the S3 object is overwritten in place).
     * Otherwise inserts a new row using [id] and [s3Key].
     */
    fun upsertFile(
        id: UUID,
        workspaceId: UUID,
        path: String,
        s3Key: String,
        contentHash: String?,
    ): WorkspaceFileRow

    /** Finds a file record by ([workspaceId], [path]), or returns `null`. */
    fun findByPath(workspaceId: UUID, path: String): WorkspaceFileRow?

    /** Finds a file record by [fileId] scoped to [workspaceId], or returns `null`. */
    fun findByFileId(workspaceId: UUID, fileId: UUID): WorkspaceFileRow?

    /** Lists all binary files registered in [workspaceId]. */
    fun listByWorkspace(workspaceId: UUID): List<WorkspaceFileRow>

    /** Hard-deletes a file record by [fileId] scoped to [workspaceId]; returns `true` if deleted. */
    fun deleteByFileId(workspaceId: UUID, fileId: UUID): Boolean
}

/** Exposed/PostgreSQL implementation of [WorkspaceFileRepository]. */
class ExposedWorkspaceFileRepository : WorkspaceFileRepository {

    override fun upsertFile(
        id: UUID,
        workspaceId: UUID,
        path: String,
        s3Key: String,
        contentHash: String?,
    ): WorkspaceFileRow = transaction {
        val inserted = WorkspaceFiles.insertIgnore {
            it[WorkspaceFiles.id]          = id
            it[WorkspaceFiles.workspaceId] = workspaceId
            it[WorkspaceFiles.path]        = path
            it[WorkspaceFiles.s3Key]       = s3Key
            it[WorkspaceFiles.contentHash] = contentHash
            it[WorkspaceFiles.createdAt]   = OffsetDateTime.now(ZoneOffset.UTC)
        }
        if (inserted.insertedCount == 0) {
            WorkspaceFiles.update({
                (WorkspaceFiles.workspaceId eq workspaceId) and (WorkspaceFiles.path eq path)
            }) {
                it[WorkspaceFiles.contentHash] = contentHash
            }
        }
        WorkspaceFiles.selectAll()
            .where { (WorkspaceFiles.workspaceId eq workspaceId) and (WorkspaceFiles.path eq path) }
            .first()
            .let { row ->
                WorkspaceFileRow(
                    id          = row[WorkspaceFiles.id],
                    workspaceId = row[WorkspaceFiles.workspaceId],
                    path        = row[WorkspaceFiles.path],
                    s3Key       = row[WorkspaceFiles.s3Key],
                    contentHash = row[WorkspaceFiles.contentHash],
                )
            }
    }

    override fun findByPath(workspaceId: UUID, path: String): WorkspaceFileRow? = transaction {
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

    override fun findByFileId(workspaceId: UUID, fileId: UUID): WorkspaceFileRow? = transaction {
        WorkspaceFiles.selectAll()
            .where { (WorkspaceFiles.id eq fileId) and (WorkspaceFiles.workspaceId eq workspaceId) }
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

    override fun listByWorkspace(workspaceId: UUID): List<WorkspaceFileRow> = transaction {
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

    override fun deleteByFileId(workspaceId: UUID, fileId: UUID): Boolean = transaction {
        WorkspaceFiles.deleteWhere {
            (WorkspaceFiles.id eq fileId) and (WorkspaceFiles.workspaceId eq workspaceId)
        } > 0
    }
}
