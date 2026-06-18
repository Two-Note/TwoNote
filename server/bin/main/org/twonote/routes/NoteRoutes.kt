package org.twonote.routes

import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.plugins.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.exceptions.ExposedSQLException
import org.twonote.repositories.NoteKeyRepository
import org.twonote.repositories.NoteRepository
import org.twonote.repositories.UserRepository
import org.twonote.repositories.WorkspaceRepository
import org.twonote.sync.api.NoteKeyRequest
import org.twonote.sync.api.NoteKeyResponse
import org.twonote.sync.api.NoteListItem
import org.twonote.sync.api.RegisterNoteRequest
import org.twonote.sync.api.RegisterNoteResponse
import org.twonote.sync.api.ShareNoteRequest
import java.util.Base64
import java.util.UUID

/**
 * Registers note and note-key routes:
 *
 * - `GET  /workspaces/{wsId}/notes`    — list notes in a workspace
 * - `POST /workspaces/{wsId}/notes`    — register a new note
 * - `DELETE /notes/{noteId}`           — soft-delete a note
 * - `GET  /notes/{noteId}/key`         — get caller's encrypted NoteKey
 * - `PUT  /notes/{noteId}/key`         — store/update caller's encrypted NoteKey
 * - `POST /notes/{noteId}/share`       — share NoteKey with another user
 */
fun Route.noteRoutes() {
    authenticate("auth-oidc") {

        // ── Notes per workspace ─────────────────────────────────────────────
        route("/workspaces/{wsId}/notes") {

            get {
                val sub  = call.principal<JWTPrincipal>()!!.payload.subject
                val user = UserRepository.findOrCreateByOidcSub(sub)
                val wsId = call.parameters["wsId"]?.let { UUID.fromString(it) }
                    ?: return@get call.respond(HttpStatusCode.BadRequest)

                if (!WorkspaceRepository.isMember(wsId, user.id))
                    return@get call.respond(HttpStatusCode.Forbidden)

                val notes = NoteRepository.listByWorkspace(wsId)
                call.respond(notes.map { NoteListItem(it.id.toString(), it.path, deleted = it.deletedAt != null) })
            }

            post {
                val sub  = call.principal<JWTPrincipal>()!!.payload.subject
                val user = UserRepository.findOrCreateByOidcSub(sub)
                val wsId = call.parameters["wsId"]?.let { UUID.fromString(it) }
                    ?: return@post call.respond(HttpStatusCode.BadRequest)

                if (!WorkspaceRepository.isMember(wsId, user.id))
                    return@post call.respond(HttpStatusCode.Forbidden)

                val req = call.receive<RegisterNoteRequest>()

                try {
                    val note = NoteRepository.register(wsId, req.path)
                    call.respond(HttpStatusCode.Created, RegisterNoteResponse(note.id.toString()))
                } catch (e: ExposedSQLException) {
                    call.respond(HttpStatusCode.Conflict, mapOf("error" to "A note at that path already exists"))
                }
            }
        }

        // ── Individual note operations ──────────────────────────────────────
        route("/notes/{noteId}") {

            delete {
                val sub    = call.principal<JWTPrincipal>()!!.payload.subject
                val user   = UserRepository.findOrCreateByOidcSub(sub)
                val noteId = call.parameters["noteId"]?.let { UUID.fromString(it) }
                    ?: return@delete call.respond(HttpStatusCode.BadRequest)

                NoteRepository.assertAccess(noteId, user.id)
                NoteRepository.softDelete(noteId)
                call.respond(HttpStatusCode.NoContent)
            }

            // ── Note key ───────────────────────────────────────────────────
            get("/key") {
                val sub    = call.principal<JWTPrincipal>()!!.payload.subject
                val user   = UserRepository.findOrCreateByOidcSub(sub)
                val noteId = call.parameters["noteId"]?.let { UUID.fromString(it) }
                    ?: return@get call.respond(HttpStatusCode.BadRequest)

                NoteRepository.assertAccess(noteId, user.id)
                val key = NoteKeyRepository.findKey(noteId, user.id)
                    ?: return@get call.respond(HttpStatusCode.NotFound)

                call.respond(NoteKeyResponse(Base64.getEncoder().encodeToString(key)))
            }

            put("/key") {
                val sub    = call.principal<JWTPrincipal>()!!.payload.subject
                val user   = UserRepository.findOrCreateByOidcSub(sub)
                val noteId = call.parameters["noteId"]?.let { UUID.fromString(it) }
                    ?: return@put call.respond(HttpStatusCode.BadRequest)

                NoteRepository.assertAccess(noteId, user.id)
                val req = call.receive<NoteKeyRequest>()
                NoteKeyRepository.upsert(noteId, user.id, Base64.getDecoder().decode(req.encryptedKey))
                call.respond(HttpStatusCode.NoContent)
            }

            post("/share") {
                val sub    = call.principal<JWTPrincipal>()!!.payload.subject
                val user   = UserRepository.findOrCreateByOidcSub(sub)
                val noteId = call.parameters["noteId"]?.let { UUID.fromString(it) }
                    ?: return@post call.respond(HttpStatusCode.BadRequest)

                NoteRepository.assertAccess(noteId, user.id)
                val req          = call.receive<ShareNoteRequest>()
                val targetUserId = runCatching { UUID.fromString(req.targetUserId) }.getOrNull()
                    ?: return@post call.respond(HttpStatusCode.BadRequest)

                NoteKeyRepository.upsert(
                    noteId,
                    targetUserId,
                    Base64.getDecoder().decode(req.encryptedKeyForTarget)
                )
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
