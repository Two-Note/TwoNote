package org.twonote.twonote

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import org.twonote.models.ApiError
import org.twonote.sync.api.AuthConfig
import org.twonote.models.OidcDiscovery
import org.twonote.plugins.configureSerialization
import org.twonote.routes.authRoutes
import org.twonote.routes.userRoutes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Integration smoke tests that wire the full application stack manually
 * (ContentNegotiation, StatusPages, Authentication, all routes) and verify
 * that the pieces work together end-to-end.
 *
 * A real OIDC provider is not required: JWT verification uses HMAC256 with a
 * test secret and a [OidcDiscovery] stub is passed directly to [authRoutes].
 */
class ApplicationTest {

    private val testDiscovery = OidcDiscovery(
        issuer = "http://test-issuer",
        authorizationEndpoint = "http://test-issuer/oauth2/authorize",
        tokenEndpoint = "http://test-issuer/oauth2/token",
        userinfoEndpoint = "http://test-issuer/userinfo",
        jwksUri = "http://test-issuer/jwks",
        endSessionEndpoint = "http://test-issuer/logout",
    )

    private val secret = "test-secret-that-is-at-least-256-bits-long-for-hs256-testing"
    private val algorithm = Algorithm.HMAC256(secret)
    private val jwtVerifier = JWT.require(algorithm).withIssuer("test-issuer").build()

    @Test
    fun `GET root should return server is running message`() = testApplication {
        application { installFullApp() }
        val response = client.get("/")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("Server is running!", response.bodyAsText())
    }

    @Test
    fun `GET auth-config should return 200`() = testApplication {
        application { installFullApp() }
        val response = client.get("/auth/config")
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `GET auth-config body should deserialize to AuthConfig with correct client and scopes`() = testApplication {
        application { installFullApp() }
        val config = Json { ignoreUnknownKeys = true }
            .decodeFromString<AuthConfig>(client.get("/auth/config").bodyAsText())
        assertEquals("test-client", config.clientId)
        assertEquals(listOf("openid", "profile"), config.scopes)
        assertTrue(config.issuer.isNotBlank())
    }

    @Test
    fun `GET auth-config body should contain all required OIDC endpoint fields`() = testApplication {
        application { installFullApp() }
        val body = client.get("/auth/config").bodyAsText()
        assertTrue(body.contains("authorization_endpoint"))
        assertTrue(body.contains("token_endpoint"))
        assertTrue(body.contains("userinfo_endpoint"))
        assertTrue(body.contains("response_type"))
        assertTrue(body.contains("code_challenge_method"))
    }

    @Test
    fun `GET me without token should return 401`() = testApplication {
        application { installFullApp() }
        val response = client.get("/me")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `GET admin without token should return 401`() = testApplication {
        application { installFullApp() }
        val response = client.get("/admin")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `GET unknown route should return 404`() = testApplication {
        application { installFullApp() }
        val response = client.get("/nonexistent")
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    private fun Application.installFullApp() {
        configureSerialization()
        install(StatusPages) {
            status(HttpStatusCode.NotFound) { call, _ ->
                call.respond(
                    HttpStatusCode.NotFound,
                    ApiError(status = 404, code = "NOT_FOUND", message = "The requested resource was not found."),
                )
            }
            status(HttpStatusCode.Forbidden) { call, _ ->
                call.respond(
                    HttpStatusCode.Forbidden,
                    ApiError(status = 403, code = "FORBIDDEN", message = "You do not have permission to access this resource."),
                )
            }
            exception<Throwable> { call, cause ->
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiError(status = 500, code = "INTERNAL_SERVER_ERROR", message = cause.message ?: "An unexpected error occurred."),
                )
            }
        }
        install(Authentication) {
            jwt("auth-oidc") {
                verifier(jwtVerifier)
                validate { JWTPrincipal(it.payload) }
                challenge { _, _ ->
                    call.respond(
                        HttpStatusCode.Unauthorized,
                        ApiError(status = 401, code = "UNAUTHORIZED", message = "Token is missing or invalid"),
                    )
                }
            }
        }
        routing {
            get("/") { call.respondText("Server is running!") }
            authRoutes(
                publicDiscovery = testDiscovery,
                clientId = "test-client",
                scopes = listOf("openid", "profile"),
            )
            userRoutes()
        }
    }
}
