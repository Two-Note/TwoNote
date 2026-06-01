package org.twonote.twonote

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import org.twonote.routes.userRoutes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UserRoutesTest {

    private val secret = "test-secret-that-is-at-least-256-bits-long-for-hs256-testing"
    private val algorithm = Algorithm.HMAC256(secret)
    private val jwtVerifier = JWT.require(algorithm)
        .withIssuer("test-issuer")
        .build()

    @Test
    fun `GET me without token should return 401`() = testApplication {
        application { installAuthAndRoutes() }
        val response = client.get("/me")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `GET me with invalid token should return 401`() = testApplication {
        application { installAuthAndRoutes() }
        val response = client.get("/me") {
            header("Authorization", "Bearer invalid-token")
        }
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `GET me with valid token should return 200`() = testApplication {
        application { installAuthAndRoutes() }
        val token = createToken("user123", "Test User", "test@example.com", listOf("studi"))
        val response = client.get("/me") {
            header("Authorization", "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `GET me body should contain sub name email and groups from token claims`() = testApplication {
        application { installAuthAndRoutes() }
        val token = createToken("user123", "Test User", "test@example.com", listOf("studi", "admin"))
        val response = client.get("/me") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        assertTrue(body.contains("\"sub\":\"user123\""))
        assertTrue(body.contains("\"name\":\"Test User\""))
        assertTrue(body.contains("\"email\":\"test@example.com\""))
        assertTrue(body.contains("\"groups\":[\"studi\",\"admin\"]"))
    }

    @Test
    fun `GET me body should be valid JSON with correct claim values`() = testApplication {
        application { installAuthAndRoutes() }
        val token = createToken("abc", "Alice", "alice@test.com", listOf("user"))
        val response = client.get("/me") {
            header("Authorization", "Bearer $token")
        }
        val json = Json.parseToJsonElement(response.bodyAsText())
        assertEquals("abc", json.jsonObject["sub"]?.jsonPrimitive?.content)
        assertEquals("Alice", json.jsonObject["name"]?.jsonPrimitive?.content)
        assertEquals("alice@test.com", json.jsonObject["email"]?.jsonPrimitive?.content)
    }

    @Test
    fun `GET admin without token should return 401`() = testApplication {
        application { installAuthAndRoutes() }
        val response = client.get("/admin")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `GET admin with invalid token should return 401`() = testApplication {
        application { installAuthAndRoutes() }
        val response = client.get("/admin") {
            header("Authorization", "Bearer bad-token")
        }
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `GET admin with non-admin token should return 403`() = testApplication {
        application { installAuthAndRoutes() }
        val token = createToken("user456", "Bob", "bob@test.com", listOf("studi"))
        val response = client.get("/admin") {
            header("Authorization", "Bearer $token")
        }
        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun `GET admin with non-admin token body should contain requires admin privileges message`() = testApplication {
        application { installAuthAndRoutes() }
        val token = createToken("user456", "Bob", "bob@test.com", listOf("studi"))
        val response = client.get("/admin") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        assertTrue(body.contains("Requires admin privileges"))
    }

    @Test
    fun `GET admin with admin token should return 200`() = testApplication {
        application { installAuthAndRoutes() }
        val token = createToken("admin1", "Admin", "admin@test.com", listOf("admin", "studi"))
        val response = client.get("/admin") {
            header("Authorization", "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `GET admin with admin token body should contain welcome greeting with username`() = testApplication {
        application { installAuthAndRoutes() }
        val token = createToken("admin1", "Admin", "admin@test.com", listOf("admin"))
        val response = client.get("/admin") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        assertTrue(body.contains("Welcome"))
        assertTrue(body.contains("Admin"))
    }

    @Test
    fun `GET me with token missing optional claims should return 200 with empty strings`() = testApplication {
        application { installAuthAndRoutes() }
        val token = JWT.create()
            .withIssuer("test-issuer")
            .sign(algorithm)
        val response = client.get("/me") {
            header("Authorization", "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, response.status)
    }

    private fun Application.installAuthAndRoutes() {
        install(ContentNegotiation) { json(Json { prettyPrint = false }) }
        install(Authentication) {
            jwt("auth-oidc") {
                verifier(jwtVerifier)
                validate { credential ->
                    JWTPrincipal(credential.payload)
                }
            }
        }
        routing {
            userRoutes()
        }
    }

    private fun createToken(sub: String, name: String, email: String, groups: List<String>): String {
        return JWT.create()
            .withIssuer("test-issuer")
            .withSubject(sub)
            .withClaim("name", name)
            .withClaim("email", email)
            .withClaim("groups", groups)
            .sign(algorithm)
    }
}
