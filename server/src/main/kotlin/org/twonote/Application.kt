package org.twonote


import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.twonote.auth.OidcService
import org.twonote.models.ApiError
import org.twonote.plugins.configureHTTP
import org.twonote.plugins.configureSecurity
import org.twonote.plugins.configureSerialization
import org.twonote.routes.authRoutes
import org.twonote.routes.userRoutes

/**
 * Application entry point.
 *
 * Starts an embedded [Netty] server on port `8080` and delegates all setup to [Application.module].
 */
fun main() {
    val host = System.getenv("SERVER_HOST") ?: "0.0.0.0"
    val port = System.getenv("SERVER_PORT")?.toIntOrNull() ?: 8081
    embeddedServer(Netty, port = port, host = host, module = Application::module)
        .start(wait = true)
}

/**
 * Ktor application module – the single wiring point for the entire server.
 *
 * Responsibilities:
 * 1. Read OIDC configuration from environment variables.
 * 2. Fetch the OIDC discovery document via [OidcService].
 * 3. Install Ktor plugins ([configureSerialization], [configureHTTP], [configureSecurity]).
 * 4. Register all route handlers ([authRoutes], [userRoutes]).
 *
 * ### Environment variables
 * | Variable               | Default                                       | Description                                                                 |
 * |------------------------|-----------------------------------------------|-----------------------------------------------------------------------------|
 * | `SERVER_HOST`          | `0.0.0.0`                                     | Interface the server binds to                                               |
 * | `SERVER_PORT`          | `8081`                                        | Port the server listens on                                                  |
 * | `OIDC_ISSUER`          | `http://localhost:9400`                       | Internal base URL used by the backend to reach the OIDC provider            |
 * | `OIDC_EXTERNAL_ISSUER` | *(same as `OIDC_ISSUER`)*                     | Public base URL the browser uses; replaces the internal URL in `/auth/config` responses |
 * | `OIDC_CLIENT_ID`       | `twonote-dev`                                 | Registered OAuth 2.0 client ID                                              |
 * | `OIDC_SCOPES`          | `openid,profile,email`                        | Comma-separated list of scopes                                              |
 */
fun Application.module() {
    // ── Config from env (with dev defaults) ────────────────────────────────
    val oidcIssuer     = System.getenv("OIDC_ISSUER")        ?: "http://localhost:9400/default"
    val oidcExternalIssuer = System.getenv("OIDC_EXTERNAL_ISSUER") ?: oidcIssuer
    val oidcClientId   = System.getenv("OIDC_CLIENT_ID")     ?: "twonote-dev"
    val oidcScopes     = (System.getenv("OIDC_SCOPES") ?: "openid,profile,email").split(",")

    // ── Auto-discover OIDC endpoints ───────────────────────────────────────
    val oidcService = OidcService(oidcIssuer)
    val discovery   = oidcService.discovery

    // Rewrite all browser-facing URLs so they use the public (external) issuer
    // base instead of the internal Docker hostname.  The backend still uses the
    // original `discovery` for its own outbound calls (token exchange, JWKS, …).
    val publicDiscovery = if (oidcExternalIssuer == oidcIssuer) discovery else {
        fun String.rebase() = replace(oidcIssuer, oidcExternalIssuer)
        discovery.copy(
            issuer = discovery.issuer.rebase(),
            authorizationEndpoint = discovery.authorizationEndpoint.rebase(),
            tokenEndpoint = discovery.tokenEndpoint.rebase(),
            userinfoEndpoint = discovery.userinfoEndpoint.rebase(),
            jwksUri = discovery.jwksUri.rebase(),
            endSessionEndpoint = discovery.endSessionEndpoint?.rebase(),
            registrationEndpoint = discovery.registrationEndpoint?.rebase(),
        )
    }

    log.info("OIDC discovery loaded from $oidcIssuer (external: $oidcExternalIssuer)")
    log.info("  authorization_endpoint = ${publicDiscovery.authorizationEndpoint}")
    log.info("  token_endpoint         = ${publicDiscovery.tokenEndpoint}")
    log.info("  jwks_uri               = ${discovery.jwksUri}")
    log.info("  userinfo_endpoint      = ${publicDiscovery.userinfoEndpoint}")

    // ── Plugins ────────────────────────────────────────────────────────────
    configureSerialization()
    configureHTTP()
    configureSecurity(discovery)
    install(StatusPages) {
        status(HttpStatusCode.NotFound) { call, _ ->
            call.respond(HttpStatusCode.NotFound, ApiError(status = HttpStatusCode.NotFound.value, code = "NOT_FOUND", message = "The requested resource was not found."))
        }
        status(HttpStatusCode.Forbidden) { call, _ ->
            call.respond(HttpStatusCode.Forbidden, ApiError(status= HttpStatusCode.Forbidden.value, code = "FORBIDDEN", message = "You do not have permission to access this resource."))
        }
        exception<Throwable> { call, cause ->
            call.application.log.error("Unhandled exception", cause)
            call.respond(HttpStatusCode.InternalServerError, ApiError(HttpStatusCode.InternalServerError.value, code = "INTERNAL_SERVER_ERROR", message = cause.message ?: "An unexpected error occurred."))
        }
    }
    // ── Routing ────────────────────────────────────────────────────────────
    routing {
        get("/") { call.respondText("Server is running!") }

        authRoutes(
            publicDiscovery = publicDiscovery,
            clientId        = oidcClientId,
            scopes          = oidcScopes,
        )

        userRoutes()
    }
}
