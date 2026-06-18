package org.twonote.routes

import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.twonote.repositories.NoteKeyRepository
import org.twonote.repositories.NoteRepository
import org.twonote.repositories.NoteUpdateRepository
import org.twonote.repositories.UserRepository
import org.twonote.sync.api.NoteUpdateDto
import org.twonote.sync.api.PushUpdateRequest
import org.twonote.sync.api.PushUpdateResponse
import java.util.Base64
import java.util.UUID

/**
 * Registers CRDT update routes:
 *
 * - `POST /notes/{noteId}/updates`         — push encrypted delta
 * - `GET  /notes/{noteId}/updates?since=N` — pull deltas since seq N
 */
fun Route.noteUpdateRoutes() {
    authenticate("auth-oidc") {
        route("/notes/{noteId}/updates") {

            post {
                val sub    = call.principal<JWTPrincipal>()!!.payload.subject
                val user   = UserRepository.findOrCreateByOidcSub(sub)
                val noteId = call.parameters["noteId"]?.let { UUID.fromString(it) }
                    ?: return@post call.respond(HttpStatusCode.BadRequest)

                NoteRepository.assertAccess(noteId, user.id)
                if (!NoteKeyRepository.hasKey(noteId, user.id))
                    return@post call.respond(HttpStatusCode.Forbidden)

                val req   = call.receive<PushUpdateRequest>()
                val seq   = NoteUpdateRepository.push(
                    noteId     = noteId,
                    deviceId   = req.deviceId,
                    nonce      = Base64.getDecoder().decode(req.nonce),
                    ciphertext = Base64.getDecoder().decode(req.ciphertext),
                )
                call.respond(HttpStatusCode.Created, PushUpdateResponse(seq))
            }

            get {
                val sub    = call.principal<JWTPrincipal>()!!.payload.subject
                val user   = UserRepository.findOrCreateByOidcSub(sub)
                val noteId = call.parameters["noteId"]?.let { UUID.fromString(it) }
                    ?: return@get call.respond(HttpStatusCode.BadRequest)

                NoteRepository.assertAccess(noteId, user.id)

                val since = call.request.queryParameters["since"]?.toLongOrNull() ?: 0L
                val enc   = Base64.getEncoder()
                val rows  = NoteUpdateRepository.listSince(noteId, since)
                call.respond(rows.map {
                    NoteUpdateDto(
                        id         = it.id.toString(),
                        seq        = it.seq,
                        deviceId   = it.deviceId,
                        nonce      = enc.encodeToString(it.nonce),
                        ciphertext = enc.encodeToString(it.ciphertext),
                    )
                })
            }
        }
    }
}
