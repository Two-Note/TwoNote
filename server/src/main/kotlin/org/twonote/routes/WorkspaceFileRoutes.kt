package org.twonote.routes

import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.twonote.repositories.AccessDeniedException
import org.twonote.repositories.UserRepository
import org.twonote.repositories.WorkspaceFileRepository
import org.twonote.repositories.WorkspaceKeyRepository
import org.twonote.repositories.WorkspaceRepository
import org.twonote.s3.GarageS3Client
import org.twonote.sync.api.PrepareWorkspaceFileResponse
import org.twonote.sync.api.WorkspaceFileItem
import org.twonote.sync.api.WorkspaceKeyRequest
import org.twonote.sync.api.WorkspaceKeyResponse
import java.util.UUID

/**
 * Registers workspace-file and workspace-key routes:
 *
 * - `GET    /workspaces/{workspaceId}/key`                — get encrypted workspace key
 * - `PUT    /workspaces/{workspaceId}/key`                — upload/replace encrypted workspace key
 * - `GET    /workspaces/{workspaceId}/files`              — list all binary files in workspace
 * - `POST   /workspaces/{workspaceId}/files/prepare`      — upsert file record + presigned PUT URL
 * - `DELETE /workspaces/{workspaceId}/files/{fileId}`     — hard-delete a file record
 */
fun Route.workspaceFileRoutes(s3: GarageS3Client = GarageS3Client()) {
    authenticate("auth-oidc") {
        route("/workspaces/{workspaceId}") {

            // ── Workspace key ─────────────────────────────────────────────────

            get("/key") {
                val sub         = call.principal<JWTPrincipal>()!!.payload.subject
                val user        = UserRepository.findOrCreateByOidcSub(sub)
                val workspaceId = call.parameters["workspaceId"]?.let { UUID.fromString(it) }
                    ?: return@get call.respond(HttpStatusCode.BadRequest)

                assertWorkspaceAccess(workspaceId, user.id)

                val encKey = WorkspaceKeyRepository.findKey(workspaceId, user.id)
                    ?: return@get call.respond(HttpStatusCode.NotFound)

                @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
                call.respond(WorkspaceKeyResponse(kotlin.io.encoding.Base64.encode(encKey)))
            }

            put("/key") {
                val sub         = call.principal<JWTPrincipal>()!!.payload.subject
                val user        = UserRepository.findOrCreateByOidcSub(sub)
                val workspaceId = call.parameters["workspaceId"]?.let { UUID.fromString(it) }
                    ?: return@put call.respond(HttpStatusCode.BadRequest)

                assertWorkspaceAccess(workspaceId, user.id)

                val req    = call.receive<WorkspaceKeyRequest>()
                @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
                val encKey = kotlin.io.encoding.Base64.decode(req.encryptedKey)
                WorkspaceKeyRepository.upsert(workspaceId, user.id, encKey)
                call.respond(HttpStatusCode.NoContent)
            }

            // ── Workspace files ───────────────────────────────────────────────

            get("/files") {
                val sub         = call.principal<JWTPrincipal>()!!.payload.subject
                val user        = UserRepository.findOrCreateByOidcSub(sub)
                val workspaceId = call.parameters["workspaceId"]?.let { UUID.fromString(it) }
                    ?: return@get call.respond(HttpStatusCode.BadRequest)

                assertWorkspaceAccess(workspaceId, user.id)

                val files = WorkspaceFileRepository.listByWorkspace(workspaceId)
                val items = files.map { f ->
                    WorkspaceFileItem(
                        fileId          = f.id.toString(),
                        path            = f.path,
                        contentHash     = f.contentHash,
                        presignedGetUrl = s3.presignedGetUrl(f.s3Key),
                    )
                }
                call.respond(items)
            }

            /**
             * Upsert a file record and return a presigned PUT URL.
             *
             * Query params:
             *   - `path`  — filename (required)
             *   - `hash`  — hex SHA-256 of the plaintext content (optional, but should always be sent)
             *
             * If the (workspaceId, path) pair already exists the existing record's hash is updated
             * and a fresh presigned PUT URL is returned so the client can overwrite the S3 object.
             */
            post("/files/prepare") {
                val sub         = call.principal<JWTPrincipal>()!!.payload.subject
                val user        = UserRepository.findOrCreateByOidcSub(sub)
                val workspaceId = call.parameters["workspaceId"]?.let { UUID.fromString(it) }
                    ?: return@post call.respond(HttpStatusCode.BadRequest)

                assertWorkspaceAccess(workspaceId, user.id)

                val path        = call.request.queryParameters["path"]
                    ?: return@post call.respond(HttpStatusCode.BadRequest)
                val contentHash = call.request.queryParameters["hash"]

                val fileId = UUID.randomUUID()
                val s3Key  = "$workspaceId/files/$fileId.enc"
                val record = WorkspaceFileRepository.upsertFile(fileId, workspaceId, path, s3Key, contentHash)

                val putUrl = s3.presignedPutUrl(record.s3Key)
                call.respond(
                    HttpStatusCode.OK,
                    PrepareWorkspaceFileResponse(record.id.toString(), putUrl)
                )
            }

            delete("/files/{fileId}") {
                val sub         = call.principal<JWTPrincipal>()!!.payload.subject
                val user        = UserRepository.findOrCreateByOidcSub(sub)
                val workspaceId = call.parameters["workspaceId"]?.let { UUID.fromString(it) }
                    ?: return@delete call.respond(HttpStatusCode.BadRequest)
                val fileId      = call.parameters["fileId"]?.let { UUID.fromString(it) }
                    ?: return@delete call.respond(HttpStatusCode.BadRequest)

                assertWorkspaceAccess(workspaceId, user.id)

                WorkspaceFileRepository.deleteByFileId(workspaceId, fileId)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

private fun assertWorkspaceAccess(workspaceId: UUID, userId: UUID) {
    if (!WorkspaceRepository.isMember(workspaceId, userId)) throw AccessDeniedException()
}
