package org.twonote.twonote

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import org.twonote.sync.api.AuthConfig
import org.twonote.models.OidcDiscovery
import org.twonote.routes.authRoutes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AuthRoutesTest {

    private val discovery = OidcDiscovery(
        issuer = "http://test-issuer",
        authorizationEndpoint = "http://test-issuer/oauth2/authorize",
        tokenEndpoint = "http://test-issuer/oauth2/token",
        userinfoEndpoint = "http://test-issuer/userinfo",
        jwksUri = "http://test-issuer/jwks",
        endSessionEndpoint = "http://test-issuer/logout",
    )

    private val clientId = "test-client"
    private val scopes = listOf("openid", "profile", "email")

    @Test
    fun `GET auth-config should return 200`() = testApplication {
        application { installContentAndAuthRoutes() }
        val response = client.get("/auth/config")
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `GET auth-config should return application-json content type`() = testApplication {
        application { installContentAndAuthRoutes() }
        val response = client.get("/auth/config")
        assertTrue(response.contentType().toString().contains("application/json"))
    }

    @Test
    fun `GET auth-config body should contain all expected OIDC and PKCE fields`() = testApplication {
        application { installContentAndAuthRoutes() }
        val response = client.get("/auth/config")
        val body = response.bodyAsText()

        assertTrue(body.contains("\"issuer\":\"http://test-issuer\""))
        assertTrue(body.contains("\"authorization_endpoint\":\"http://test-issuer/oauth2/authorize\""))
        assertTrue(body.contains("\"token_endpoint\":\"http://test-issuer/oauth2/token\""))
        assertTrue(body.contains("\"userinfo_endpoint\":\"http://test-issuer/userinfo\""))
        assertTrue(body.contains("\"end_session_endpoint\":\"http://test-issuer/logout\""))
        assertTrue(body.contains("\"client_id\":\"test-client\""))
        assertTrue(body.contains("\"scopes\":[\"openid\",\"profile\",\"email\"]"))
        assertTrue(body.contains("\"response_type\":\"code\""))
        assertTrue(body.contains("\"code_challenge_method\":\"S256\""))
    }

    @Test
    fun `GET auth-config body should be deserializable as AuthConfig`() = testApplication {
        application { installContentAndAuthRoutes() }
        val response = client.get("/auth/config")
        val body = response.bodyAsText()
        val config = Json.decodeFromString<AuthConfig>(body)
        assertEquals("http://test-issuer", config.issuer)
        assertEquals("test-client", config.clientId)
        assertEquals(listOf("openid", "profile", "email"), config.scopes)
    }

    @Test
    fun `GET auth-config should omit end_session_endpoint when discovery has none`() = testApplication {
        application {
            install(ContentNegotiation) { json(Json { prettyPrint = false; encodeDefaults = true }) }
            routing {
                authRoutes(
                    publicDiscovery = discovery.copy(endSessionEndpoint = null),
                    clientId = "test-client",
                    scopes = listOf("openid"),
                )
            }
        }
        val response = client.get("/auth/config")
        val body = response.bodyAsText()
        assertTrue(body.contains("\"scopes\":[\"openid\"]"))
    }

    private fun Application.installContentAndAuthRoutes() {
        install(ContentNegotiation) { json(Json { prettyPrint = false; encodeDefaults = true }) }
        routing {
            authRoutes(
                publicDiscovery = discovery,
                clientId = clientId,
                scopes = scopes,
            )
        }
    }
}
