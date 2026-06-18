package org.twonote.routes

import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.twonote.sync.api.AuthConfig
import org.twonote.models.OidcDiscovery

/**
 * Registers the public authentication endpoint.
 *
 * ### Endpoint
 * - `GET /auth/config` – returns the OIDC configuration the client needs to start a PKCE flow.
 *
 * @param publicDiscovery OIDC discovery document with URLs rewritten to the public base URL.
 * @param clientId the OAuth 2.0 client ID registered with the OIDC provider.
 * @param scopes the OAuth 2.0 scopes to request (e.g. `["openid", "profile", "email"]`).
 */
fun Route.authRoutes(
    publicDiscovery: OidcDiscovery,
    clientId: String,
    scopes: List<String>,
) {
    get("/auth/config") {
        call.respond<AuthConfig>(
            AuthConfig(
                issuer = publicDiscovery.issuer,
                authorizationEndpoint = publicDiscovery.authorizationEndpoint,
                tokenEndpoint = publicDiscovery.tokenEndpoint,
                userinfoEndpoint = publicDiscovery.userinfoEndpoint,
                endSessionEndpoint = publicDiscovery.endSessionEndpoint,
                clientId = clientId,
                scopes = scopes,
            )
        )
    }
}
