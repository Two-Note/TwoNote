package org.twonote.plugins

import com.auth0.jwk.JwkProviderBuilder
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import org.twonote.models.ApiError
import org.twonote.models.OidcDiscovery
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Installs Ktor's [Authentication] plugin and configures a JWT validator named `"auth-oidc"`.
 *
 * Tokens are verified against the OIDC provider's public keys fetched from [OidcDiscovery.jwksUri].
 * The JWK set is cached for 24 hours (max 10 keys) to avoid hitting the provider on every request.
 *
 * ### Usage
 * Protect a route by wrapping it in `authenticate("auth-oidc") { … }`.  Inside that block,
 * retrieve the validated principal with `call.principal<JWTPrincipal>()`.
 *
 * ### Error responses
 * - `401 Unauthorized` – token is missing, expired, or has an invalid signature.
 *
 * @param discovery The OIDC provider's discovery document; [OidcDiscovery.jwksUri] and
 *   [OidcDiscovery.issuer] are used to build and configure the JWK provider.
 */
fun Application.configureSecurity(discovery: OidcDiscovery) {
    val jwkProvider = JwkProviderBuilder(URI(discovery.jwksUri).toURL())
        .cached(10, 24, TimeUnit.HOURS)
        .build()

    install(Authentication) {
        jwt("auth-oidc") {
            realm = "TwoNote-API"

            verifier(jwkProvider, discovery.issuer) {
                acceptLeeway(3)
            }

            validate { credential ->
                JWTPrincipal(credential.payload)
            }
            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ApiError(
                        status = HttpStatusCode.Unauthorized.value,
                        code = "UNAUTHORIZED",
                        message = "Token is missing or invalid"
                    )
                )
            }
        }
    }
}
