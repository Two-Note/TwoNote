package org.twonote.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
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

/**
 * Registers note and note-key routes:
 *
 * - `GET    /workspaces/{wsId}/notes` — list notes in a workspace
 * - `POST   /workspaces/{wsId}/notes` — register a new note (or restore soft-deleted)
 * - `DELETE /notes/{noteId}`          — soft-delete a note
 * - `GET    /notes/{noteId}/key`      — get caller's encrypted NoteKey
 * - `PUT    /notes/{noteId}/key`      — store/update caller's encrypted NoteKey
 * - `POST   /notes/{noteId}/share`    — share NoteKey with another workspace member
 */
fun Route.noteRoutes(
    users: UserRepository,
    workspaces: WorkspaceRepository,
    notes: NoteRepository,
    noteKeys: NoteKeyRepository,
) {
    authenticate("auth-oidc") {

        // ── Notes per workspace ─────────────────────────────────────────────
        route("/workspaces/{wsId}/notes") {

            get {
                val user = call.requireUser(users)
                val wsId = call.requireUuidParam("wsId")
                assertWorkspaceAccess(workspaces, wsId, user.id)

                val list = notes.listByWorkspace(wsId)
                call.respond(list.map { NoteListItem(it.id.toString(), it.path, deleted = it.deletedAt != null) })
            }

            post {
                val user = call.requireUser(users)
                val wsId = call.requireUuidParam("wsId")
                assertWorkspaceAccess(workspaces, wsId, user.id)

                val req = call.receive<RegisterNoteRequest>()
                if (req.path.isBlank()) throw InvalidRequestException("Note path must not be blank")

                val note = notes.register(wsId, req.path)
                call.respond(HttpStatusCode.Created, RegisterNoteResponse(note.id.toString()))
            }
        }

        // ── Individual note operations ──────────────────────────────────────
        route("/notes/{noteId}") {

            delete {
                val user = call.requireUser(users)
                val noteId = call.requireUuidParam("noteId")

                notes.assertAccess(noteId, user.id)
                notes.softDelete(noteId)
                call.respond(HttpStatusCode.NoContent)
            }

            get("/key") {
                val user = call.requireUser(users)
                val noteId = call.requireUuidParam("noteId")

                notes.assertAccess(noteId, user.id)
                val key = noteKeys.findKey(noteId, user.id)
                    ?: return@get call.respond(HttpStatusCode.NotFound)

                call.respond(NoteKeyResponse(key.encodeBase64()))
            }

            put("/key") {
                val user = call.requireUser(users)
                val noteId = call.requireUuidParam("noteId")

                notes.assertAccess(noteId, user.id)
                val req = call.receive<NoteKeyRequest>()
                noteKeys.upsert(noteId, user.id, req.encryptedKey.decodeBase64OrThrow("encryptedKey"))
                call.respond(HttpStatusCode.NoContent)
            }

            post("/share") {
                val user = call.requireUser(users)
                val noteId = call.requireUuidParam("noteId")

                val note = notes.assertAccess(noteId, user.id)
                val req = call.receive<ShareNoteRequest>()
                val targetUserId = parseUuidOrThrow(req.targetUserId, "targetUserId")

                users.findById(targetUserId)
                    ?: throw NotFoundException("Target user not found")
                if (!workspaces.isMember(note.workspaceId, targetUserId)) {
                    throw InvalidRequestException("Target user is not a member of this workspace")
                }

                noteKeys.upsert(
                    noteId = noteId,
                    userId = targetUserId,
                    encryptedKey = req.encryptedKeyForTarget.decodeBase64OrThrow("encryptedKeyForTarget"),
                )
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
