package org.twonote.routes

import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.twonote.repositories.UserRepository
import org.twonote.repositories.WorkspaceRepository
import org.twonote.sync.api.CreateWorkspaceRequest
import org.twonote.sync.api.WorkspaceResponse
import java.util.UUID

/**
 * Registers workspace routes:
 * - `GET  /workspaces`       — list workspaces the caller is a member of
 * - `POST /workspaces`       — create a new workspace
 */
fun Route.workspaceRoutes() {
    authenticate("auth-oidc") {
        route("/workspaces") {

            get {
                val sub  = call.principal<JWTPrincipal>()!!.payload.subject
                val user = UserRepository.findOrCreateByOidcSub(sub)
                val workspaces = WorkspaceRepository.listForUser(user.id)
                call.respond(workspaces.map { WorkspaceResponse(it.id.toString(), it.name) })
            }

            post {
                val sub  = call.principal<JWTPrincipal>()!!.payload.subject
                val user = UserRepository.findOrCreateByOidcSub(sub)
                val req  = call.receive<CreateWorkspaceRequest>()
                val ws   = WorkspaceRepository.create(user.id, req.name)
                call.respond(HttpStatusCode.Created, WorkspaceResponse(ws.id.toString(), ws.name))
            }
        }
    }
}
