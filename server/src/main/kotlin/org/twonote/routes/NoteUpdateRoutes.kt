package org.twonote.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.twonote.repositories.NoteKeyRepository
import org.twonote.repositories.NoteRepository
import org.twonote.repositories.NoteUpdateRepository
import org.twonote.repositories.UserRepository
import org.twonote.sync.api.NoteUpdateDto
import org.twonote.sync.api.PushUpdateRequest
import org.twonote.sync.api.PushUpdateResponse

private const val MAX_UPDATE_PAGE_LIMIT = 2000

/**
 * Registers CRDT update routes:
 *
 * - `POST /notes/{noteId}/updates`                    — push encrypted delta
 * - `GET  /notes/{noteId}/updates?since=N&limit=M`    — pull deltas since seq N
 */
fun Route.noteUpdateRoutes(
    users: UserRepository,
    notes: NoteRepository,
    noteKeys: NoteKeyRepository,
    noteUpdates: NoteUpdateRepository,
) {
    authenticate("auth-oidc") {
        route("/notes/{noteId}/updates") {

            post {
                val user = call.requireUser(users)
                val noteId = call.requireUuidParam("noteId")

                notes.assertAccess(noteId, user.id)
                if (!noteKeys.hasKey(noteId, user.id)) {
                    return@post call.respond(HttpStatusCode.Forbidden)
                }

                val req = call.receive<PushUpdateRequest>()
                val seq = noteUpdates.push(
                    noteId = noteId,
                    deviceId = req.deviceId,
                    nonce = req.nonce.decodeBase64OrThrow("nonce"),
                    ciphertext = req.ciphertext.decodeBase64OrThrow("ciphertext"),
                )
                call.respond(HttpStatusCode.Created, PushUpdateResponse(seq))
            }

            get {
                val user = call.requireUser(users)
                val noteId = call.requireUuidParam("noteId")

                notes.assertAccess(noteId, user.id)

                val since = call.request.queryParameters["since"]?.toLongOrNull() ?: 0L
                val limit = (call.request.queryParameters["limit"]?.toIntOrNull()
                    ?: NoteUpdateRepository.DEFAULT_PAGE_LIMIT)
                    .coerceIn(1, MAX_UPDATE_PAGE_LIMIT)

                val rows = noteUpdates.listSince(noteId, since, limit)
                call.respond(rows.map {
                    NoteUpdateDto(
                        id = it.id.toString(),
                        seq = it.seq,
                        deviceId = it.deviceId,
                        nonce = it.nonce.encodeBase64(),
                        ciphertext = it.ciphertext.encodeBase64(),
                    )
                })
            }
        }
    }
}
