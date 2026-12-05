package org.twonote.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.twonote.repositories.UserRepository
import org.twonote.repositories.WorkspaceRepository
import org.twonote.sync.api.CreateWorkspaceRequest
import org.twonote.sync.api.WorkspaceResponse

/**
 * Registers workspace routes:
 *
 * - `GET  /workspaces` — list workspaces the caller is a member of
 * - `POST /workspaces` — create a new workspace
 */
fun Route.workspaceRoutes(
    users: UserRepository,
    workspaces: WorkspaceRepository,
) {
    authenticate("auth-oidc") {
        route("/workspaces") {

            get {
                val user = call.requireUser(users)
                val list = workspaces.listForUser(user.id)
                call.respond(list.map { WorkspaceResponse(it.id.toString(), it.name) })
            }

            post {
                val user = call.requireUser(users)
                val req = call.receive<CreateWorkspaceRequest>()
                if (req.name.isBlank()) throw InvalidRequestException("Workspace name must not be blank")
                val ws = workspaces.create(user.id, req.name)
                call.respond(HttpStatusCode.Created, WorkspaceResponse(ws.id.toString(), ws.name))
            }
        }
    }
}
