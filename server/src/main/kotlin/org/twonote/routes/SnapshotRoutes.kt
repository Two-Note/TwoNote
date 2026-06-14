package org.twonote.routes

import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.twonote.repositories.NoteRepository
import org.twonote.repositories.NoteSnapshotRepository
import org.twonote.repositories.UserRepository
import org.twonote.s3.GarageS3Client
import org.twonote.sync.api.ConfirmSnapshotRequest
import org.twonote.sync.api.PrepareSnapshotResponse
import org.twonote.sync.api.SnapshotResponse
import java.util.UUID

/**
 * Registers snapshot routes:
 *
 * - `GET  /notes/{noteId}/snapshot`          — get latest snapshot + presigned GET URL
 * - `POST /notes/{noteId}/snapshot/prepare`  — allocate S3 key + presigned PUT URL
 * - `POST /notes/{noteId}/snapshot/confirm`  — record snapshot row after upload
 */
fun Route.snapshotRoutes(s3: GarageS3Client = GarageS3Client()) {
    authenticate("auth-oidc") {
        route("/notes/{noteId}/snapshot") {

            get {
                val sub    = call.principal<JWTPrincipal>()!!.payload.subject
                val user   = UserRepository.findOrCreateByOidcSub(sub)
                val noteId = call.parameters["noteId"]?.let { UUID.fromString(it) }
                    ?: return@get call.respond(HttpStatusCode.BadRequest)

                NoteRepository.assertAccess(noteId, user.id)

                val snapshot = NoteSnapshotRepository.findLatest(noteId)
                    ?: return@get call.respond(HttpStatusCode.NoContent)

                val getUrl = s3.presignedGetUrl(snapshot.s3Key)
                call.respond(SnapshotResponse(snapshot.s3Key, snapshot.seqUpTo, getUrl))
            }

            post("/prepare") {
                val sub    = call.principal<JWTPrincipal>()!!.payload.subject
                val user   = UserRepository.findOrCreateByOidcSub(sub)
                val noteId = call.parameters["noteId"]?.let { UUID.fromString(it) }
                    ?: return@post call.respond(HttpStatusCode.BadRequest)

                NoteRepository.assertAccess(noteId, user.id)

                val note       = NoteRepository.findById(noteId)!!
                val snapshotId = UUID.randomUUID()
                val s3Key      = "${note.workspaceId}/${noteId}/${snapshotId}.enc"

                NoteSnapshotRepository.createWithId(snapshotId, noteId, s3Key)
                val putUrl = s3.presignedPutUrl(s3Key)

                call.respond(HttpStatusCode.Created, PrepareSnapshotResponse(snapshotId.toString(), putUrl))
            }

            post("/confirm") {
                val sub    = call.principal<JWTPrincipal>()!!.payload.subject
                val user   = UserRepository.findOrCreateByOidcSub(sub)
                val noteId = call.parameters["noteId"]?.let { UUID.fromString(it) }
                    ?: return@post call.respond(HttpStatusCode.BadRequest)

                NoteRepository.assertAccess(noteId, user.id)

                val req        = call.receive<ConfirmSnapshotRequest>()
                val snapshotId = runCatching { UUID.fromString(req.snapshotId) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest)

                val updated = NoteSnapshotRepository.confirm(snapshotId, req.seqUpTo)
                if (!updated) return@post call.respond(HttpStatusCode.NotFound)

                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
