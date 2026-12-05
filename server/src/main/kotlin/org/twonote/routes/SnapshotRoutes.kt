package org.twonote.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.log
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.twonote.repositories.NoteRepository
import org.twonote.repositories.NoteSnapshotRepository
import org.twonote.repositories.UserRepository
import org.twonote.s3.ObjectStorageClient
import org.twonote.sync.api.ConfirmSnapshotRequest
import org.twonote.sync.api.PrepareSnapshotResponse
import org.twonote.sync.api.SnapshotResponse
import java.util.UUID

/**
 * Registers snapshot routes:
 *
 * - `GET  /notes/{noteId}/snapshot`         — get latest confirmed snapshot + presigned GET URL
 * - `POST /notes/{noteId}/snapshot/prepare` — allocate S3 key + presigned PUT URL
 * - `POST /notes/{noteId}/snapshot/confirm` — mark snapshot confirmed after S3 upload
 */
fun Route.snapshotRoutes(
    users: UserRepository,
    notes: NoteRepository,
    noteSnapshots: NoteSnapshotRepository,
    s3: ObjectStorageClient,
) {
    authenticate("auth-oidc") {
        route("/notes/{noteId}/snapshot") {

            get {
                val user = call.requireUser(users)
                val noteId = call.requireUuidParam("noteId")

                notes.assertAccess(noteId, user.id)

                val snapshot = noteSnapshots.findLatest(noteId)
                    ?: return@get call.respond(HttpStatusCode.NoContent)

                val getUrl = s3.presignedGetUrl(snapshot.s3Key)
                call.respond(SnapshotResponse(snapshot.s3Key, snapshot.seqUpTo, getUrl))
            }

            post("/prepare") {
                val user = call.requireUser(users)
                val noteId = call.requireUuidParam("noteId")

                val note = notes.assertAccess(noteId, user.id)
                val snapshotId = UUID.randomUUID()
                val s3Key = "${note.workspaceId}/${noteId}/${snapshotId}.enc"

                noteSnapshots.createWithId(snapshotId, noteId, s3Key)
                val putUrl = s3.presignedPutUrl(s3Key)

                call.respond(HttpStatusCode.Created, PrepareSnapshotResponse(snapshotId.toString(), putUrl))
            }

            post("/confirm") {
                val user = call.requireUser(users)
                val noteId = call.requireUuidParam("noteId")

                notes.assertAccess(noteId, user.id)

                val req = call.receive<ConfirmSnapshotRequest>()
                val snapshotId = parseUuidOrThrow(req.snapshotId, "snapshotId")

                val updated = noteSnapshots.confirm(noteId, snapshotId, req.seqUpTo)
                if (!updated) return@post call.respond(HttpStatusCode.NotFound)

                val obsoleteKeys = noteSnapshots.deleteOlderSnapshots(noteId, snapshotId)
                for (key in obsoleteKeys) {
                    runCatching { s3.deleteObject(key) }
                        .onFailure { call.application.log.warn("Best-effort S3 delete failed for snapshot $key: ${it.message}") }
                }

                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
