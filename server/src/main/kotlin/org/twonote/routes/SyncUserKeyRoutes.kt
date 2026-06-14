package org.twonote.routes

import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.exceptions.ExposedSQLException
import org.twonote.repositories.UserKeyRepository
import org.twonote.repositories.UserRepository
import org.twonote.repositories.toResponse
import org.twonote.sync.api.PublicKeyResponse
import org.twonote.sync.api.UploadKeysRequest
import java.util.Base64
import java.util.UUID

/**
 * Registers sync-related user-key routes:
 *
 * - `POST /user/keys`         — upload keypair blobs (first setup)
 * - `PUT  /user/keys`         — update keypair blobs (passphrase change / recovery)
 * - `GET  /user/keys`         — fetch caller's blobs + public key
 * - `GET  /users/{userId}/pubkey` — fetch another user's public key only
 */
fun Route.syncUserKeyRoutes() {
    authenticate("auth-oidc") {
        route("/user/keys") {

            post {
                val sub  = call.principal<JWTPrincipal>()!!.payload.subject
                val user = UserRepository.findOrCreateByOidcSub(sub)
                val req  = call.receive<UploadKeysRequest>()

                if (UserKeyRepository.findByUserId(user.id) != null) {
                    call.respond(
                        HttpStatusCode.Conflict,
                        mapOf("error" to "Keys already exist — use PUT to update")
                    )
                    return@post
                }

                try {
                    UserKeyRepository.insert(user.id, req)
                } catch (e: ExposedSQLException) {
                    call.respond(
                        HttpStatusCode.Conflict,
                        mapOf("error" to "Keys already exist — use PUT to update")
                    )
                    return@post
                }

                call.respond(HttpStatusCode.Created)
            }

            put {
                val sub  = call.principal<JWTPrincipal>()!!.payload.subject
                val user = UserRepository.findOrCreateByOidcSub(sub)
                val req  = call.receive<UploadKeysRequest>()

                UserKeyRepository.update(user.id, req)
                call.respond(HttpStatusCode.NoContent)
            }

            get {
                val sub  = call.principal<JWTPrincipal>()!!.payload.subject
                val user = UserRepository.findOrCreateByOidcSub(sub)
                val row  = UserKeyRepository.findByUserId(user.id)
                    ?: return@get call.respond(HttpStatusCode.NotFound)

                call.respond(row.toResponse())
            }
        }

        get("/users/{userId}/pubkey") {
            val userIdStr = call.parameters["userId"]
                ?: return@get call.respond(HttpStatusCode.BadRequest)
            val userId = runCatching { UUID.fromString(userIdStr) }.getOrNull()
                ?: return@get call.respond(HttpStatusCode.BadRequest)

            val pubKey = UserKeyRepository.findPublicKeyByUserId(userId)
                ?: return@get call.respond(HttpStatusCode.NotFound)

            call.respond(PublicKeyResponse(Base64.getEncoder().encodeToString(pubKey)))
        }
    }
}
