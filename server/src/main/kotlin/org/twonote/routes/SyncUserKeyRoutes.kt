package org.twonote.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import org.twonote.repositories.ConflictException
import org.twonote.repositories.UserKeyRepository
import org.twonote.repositories.UserKeyRow
import org.twonote.repositories.UserRepository
import org.twonote.sync.api.PublicKeyResponse
import org.twonote.sync.api.UploadKeysRequest
import org.twonote.sync.api.UserKeysResponse

/**
 * Registers sync-related user-key routes:
 *
 * - `POST /user/keys`           — upload keypair blobs (first setup)
 * - `PUT  /user/keys`           — update keypair blobs (passphrase change / recovery)
 * - `GET  /user/keys`           — fetch caller's blobs + public key
 * - `GET  /users/{userId}/pubkey` — fetch another user's public key only
 */
fun Route.syncUserKeyRoutes(
    users: UserRepository,
    userKeys: UserKeyRepository,
) {
    authenticate("auth-oidc") {
        route("/user/keys") {

            post {
                val user = call.requireUser(users)
                val req = call.receive<UploadKeysRequest>()

                if (userKeys.findByUserId(user.id) != null) {
                    throw ConflictException("Keys already exist — use PUT to update")
                }

                val row = req.toUserKeyRow(user.id)
                userKeys.insert(row)

                call.respond(HttpStatusCode.Created)
            }

            put {
                val user = call.requireUser(users)
                val req = call.receive<UploadKeysRequest>()
                val updated = userKeys.update(req.toUserKeyRow(user.id))
                if (!updated) {
                    call.respond(HttpStatusCode.NotFound)
                    return@put
                }
                call.respond(HttpStatusCode.NoContent)
            }

            get {
                val user = call.requireUser(users)
                val row = userKeys.findByUserId(user.id)
                    ?: return@get call.respond(HttpStatusCode.NotFound)

                call.respond(row.toResponse())
            }
        }

        get("/users/{userId}/pubkey") {
            val userId = call.requireUuidParam("userId")
            val pubKey = userKeys.findPublicKeyByUserId(userId)
                ?: return@get call.respond(HttpStatusCode.NotFound)

            call.respond(PublicKeyResponse(pubKey.encodeBase64()))
        }
    }
}

private fun UploadKeysRequest.toUserKeyRow(userId: java.util.UUID): UserKeyRow = UserKeyRow(
    userId = userId,
    publicKey = publicKey.decodeBase64OrThrow("publicKey"),
    encryptedPrivateKey = encryptedPrivateKey.decodeBase64OrThrow("encryptedPrivateKey"),
    kdfSalt = kdfSalt.decodeBase64OrThrow("kdfSalt"),
    kdfIterations = kdfIterations,
    recoveryEncryptedPrivateKey = recoveryEncryptedPrivateKey.decodeBase64OrThrow("recoveryEncryptedPrivateKey"),
    recoveryKdfSalt = recoveryKdfSalt.decodeBase64OrThrow("recoveryKdfSalt"),
)

private fun UserKeyRow.toResponse(): UserKeysResponse = UserKeysResponse(
    publicKey = publicKey.encodeBase64(),
    encryptedPrivateKey = encryptedPrivateKey.encodeBase64(),
    kdfSalt = kdfSalt.encodeBase64(),
    kdfIterations = kdfIterations,
    recoveryEncryptedPrivateKey = recoveryEncryptedPrivateKey.encodeBase64(),
    recoveryKdfSalt = recoveryKdfSalt.encodeBase64(),
)
