package org.twonote.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.log
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import org.twonote.repositories.UserRepository
import org.twonote.repositories.WorkspaceFileRepository
import org.twonote.repositories.WorkspaceKeyRepository
import org.twonote.repositories.WorkspaceRepository
import org.twonote.s3.ObjectStorageClient
import org.twonote.sync.api.PrepareWorkspaceFileResponse
import org.twonote.sync.api.WorkspaceFileItem
import org.twonote.sync.api.WorkspaceKeyRequest
import org.twonote.sync.api.WorkspaceKeyResponse
import java.util.UUID

/**
 * Registers workspace-file and workspace-key routes:
 *
 * - `GET    /workspaces/{workspaceId}/key`            — get encrypted workspace key
 * - `PUT    /workspaces/{workspaceId}/key`            — upload/replace encrypted workspace key
 * - `GET    /workspaces/{workspaceId}/files`          — list all binary files in workspace
 * - `POST   /workspaces/{workspaceId}/files/prepare`  — upsert file record + presigned PUT URL
 * - `DELETE /workspaces/{workspaceId}/files/{fileId}` — hard-delete a file record
 */
fun Route.workspaceFileRoutes(
    users: UserRepository,
    workspaces: WorkspaceRepository,
    workspaceKeys: WorkspaceKeyRepository,
    workspaceFiles: WorkspaceFileRepository,
    s3: ObjectStorageClient,
) {
    authenticate("auth-oidc") {
        route("/workspaces/{workspaceId}") {

            // ── Workspace key ─────────────────────────────────────────────────

            get("/key") {
                val user = call.requireUser(users)
                val workspaceId = call.requireUuidParam("workspaceId")
                assertWorkspaceAccess(workspaces, workspaceId, user.id)

                val encKey = workspaceKeys.findKey(workspaceId, user.id)
                    ?: return@get call.respond(HttpStatusCode.NotFound)

                call.respond(WorkspaceKeyResponse(encKey.encodeBase64()))
            }

            put("/key") {
                val user = call.requireUser(users)
                val workspaceId = call.requireUuidParam("workspaceId")
                assertWorkspaceAccess(workspaces, workspaceId, user.id)

                val req = call.receive<WorkspaceKeyRequest>()
                val encKey = req.encryptedKey.decodeBase64OrThrow("encryptedKey")
                workspaceKeys.upsert(workspaceId, user.id, encKey)
                call.respond(HttpStatusCode.NoContent)
            }

            // ── Workspace files ───────────────────────────────────────────────

            get("/files") {
                val user = call.requireUser(users)
                val workspaceId = call.requireUuidParam("workspaceId")
                assertWorkspaceAccess(workspaces, workspaceId, user.id)

                val files = workspaceFiles.listByWorkspace(workspaceId)
                val items = files.map { f ->
                    WorkspaceFileItem(
                        fileId = f.id.toString(),
                        path = f.path,
                        contentHash = f.contentHash,
                        presignedGetUrl = s3.presignedGetUrl(f.s3Key),
                    )
                }
                call.respond(items)
            }

            /**
             * Upsert a file record and return a presigned PUT URL.
             *
             * Query params:
             * - `path` — relative file path (required)
             * - `hash` — hex SHA-256 of the plaintext content (optional)
             */
            post("/files/prepare") {
                val user = call.requireUser(users)
                val workspaceId = call.requireUuidParam("workspaceId")
                assertWorkspaceAccess(workspaces, workspaceId, user.id)

                val path = call.request.queryParameters["path"]
                    ?.takeIf { it.isNotBlank() }
                    ?: throw InvalidRequestException("Missing or blank query parameter 'path'")
                val contentHash = call.request.queryParameters["hash"]

                val fileId = UUID.randomUUID()
                val s3Key = "$workspaceId/files/$fileId.enc"
                val record = workspaceFiles.upsertFile(fileId, workspaceId, path, s3Key, contentHash)

                val putUrl = s3.presignedPutUrl(record.s3Key)
                call.respond(
                    HttpStatusCode.OK,
                    PrepareWorkspaceFileResponse(record.id.toString(), putUrl)
                )
            }

            delete("/files/{fileId}") {
                val user = call.requireUser(users)
                val workspaceId = call.requireUuidParam("workspaceId")
                val fileId = call.requireUuidParam("fileId")
                assertWorkspaceAccess(workspaces, workspaceId, user.id)

                val existing = workspaceFiles.findByFileId(workspaceId, fileId)
                val deleted = workspaceFiles.deleteByFileId(workspaceId, fileId)
                if (deleted && existing != null) {
                    runCatching { s3.deleteObject(existing.s3Key) }
                        .onFailure { call.application.log.warn("Best-effort S3 delete failed for ${existing.s3Key}: ${it.message}") }
                }
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
