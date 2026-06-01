package org.twonote.routes

import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Registers the user-facing, JWT-protected routes on this [Route].
 *
 * All routes declared here require a valid Bearer token issued by the configured OIDC provider.
 * Requests without a token, or with an invalid/expired token, receive `401 Unauthorized`
 * (handled by the `"auth-oidc"` challenge in [org.twonote.plugins.configureSecurity]).
 *
 * ### Endpoints
 * - `GET /me` – returns basic profile information extracted from the JWT.
 * - `GET /admin` – returns an admin greeting; requires the `"admin"` group claim.
 */
fun Route.userRoutes() {
    authenticate("auth-oidc") {

        // Returns the authenticated user's profile claims from the JWT payload.
        // Authentication: Bearer token (JWT).
        get("/me") {
            val p = call.principal<JWTPrincipal>()!!
            val groups = p.payload.getClaim("groups")?.asList(String::class.java) ?: emptyList()
            call.respond(buildJsonObject {
                put("sub", p.payload.subject ?: "")
                put("name", p.payload.getClaim("name")?.asString() ?: "")
                put("email", p.payload.getClaim("email")?.asString() ?: "")
                put("groups", buildJsonArray { groups.forEach { add(it) } })
            })
        }

        // Admin-only endpoint — requires "admin" in the JWT groups claim.
        // 200 OK or 403 Forbidden.
        get("/admin") {
            val p = call.principal<JWTPrincipal>()!!
            val groups = p.payload.getClaim("groups")?.asList(String::class.java) ?: emptyList()
            if ("admin" !in groups) {
                call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Requires admin privileges"))
                return@get
            }
            call.respond(mapOf("message" to "Welcome ${p.payload.getClaim("name")?.asString()} (Admin)"))
        }
    }
}
