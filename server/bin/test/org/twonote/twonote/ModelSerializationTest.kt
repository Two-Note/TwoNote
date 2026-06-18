package org.twonote.twonote

import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import org.twonote.models.ApiError
import org.twonote.sync.api.AuthConfig
import org.twonote.models.OidcDiscovery
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ModelSerializationTest {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    @Test
    fun `OidcDiscovery should survive a serialize-deserialize roundtrip`() {
        val original = OidcDiscovery(
            issuer = "http://localhost:9400/default",
            authorizationEndpoint = "http://localhost:9400/default/oauth2/authorize",
            tokenEndpoint = "http://localhost:9400/default/oauth2/token",
            userinfoEndpoint = "http://localhost:9400/default/userinfo",
            jwksUri = "http://localhost:9400/default/jwks",
            endSessionEndpoint = "http://localhost:9400/default/logout",
            scopesSupported = listOf("openid", "profile", "email"),
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<OidcDiscovery>(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun `OidcDiscovery should silently ignore unknown fields during deserialization`() {
        val jsonStr = """
            {
                "issuer": "http://test",
                "authorization_endpoint": "http://test/auth",
                "token_endpoint": "http://test/token",
                "userinfo_endpoint": "http://test/userinfo",
                "jwks_uri": "http://test/jwks",
                "unknown_field": "should be ignored"
            }
        """.trimIndent()
        val discovery = json.decodeFromString<OidcDiscovery>(jsonStr)
        assertEquals("http://test", discovery.issuer)
    }

    @Test
    fun `OidcDiscovery should deserialize snake_case field names to the correct properties`() {
        val jsonStr = """
            {
                "issuer": "http://test",
                "authorization_endpoint": "http://test/auth",
                "token_endpoint": "http://test/token",
                "userinfo_endpoint": "http://test/userinfo",
                "jwks_uri": "http://test/jwks"
            }
        """.trimIndent()
        val discovery = json.decodeFromString<OidcDiscovery>(jsonStr)
        assertEquals("http://test/auth", discovery.authorizationEndpoint)
        assertEquals("http://test/token", discovery.tokenEndpoint)
        assertEquals("http://test/userinfo", discovery.userinfoEndpoint)
        assertEquals("http://test/jwks", discovery.jwksUri)
    }

    @Test
    fun `OidcDiscovery optional endpoints should default to null when absent from JSON`() {
        val jsonStr = """
            {
                "issuer": "http://test",
                "authorization_endpoint": "http://test/auth",
                "token_endpoint": "http://test/token",
                "userinfo_endpoint": "http://test/userinfo",
                "jwks_uri": "http://test/jwks"
            }
        """.trimIndent()
        val discovery = json.decodeFromString<OidcDiscovery>(jsonStr)
        assertEquals(null, discovery.endSessionEndpoint)
        assertEquals(null, discovery.registrationEndpoint)
    }

    @Test
    fun `AuthConfig should survive a serialize-deserialize roundtrip`() {
        val original = AuthConfig(
            issuer = "http://localhost:9400/default",
            authorizationEndpoint = "http://localhost:9400/default/oauth2/authorize",
            tokenEndpoint = "http://localhost:9400/default/oauth2/token",
            userinfoEndpoint = "http://localhost:9400/default/userinfo",
            endSessionEndpoint = "http://localhost:9400/default/logout",
            clientId = "twonote-dev",
            scopes = listOf("openid", "profile", "email"),
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<AuthConfig>(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun `AuthConfig should deserialize snake_case field names to the correct properties`() {
        val jsonStr = """
            {
                "issuer": "http://test",
                "authorization_endpoint": "http://test/auth",
                "token_endpoint": "http://test/token",
                "userinfo_endpoint": "http://test/userinfo",
                "client_id": "test-client",
                "scopes": ["openid"]
            }
        """.trimIndent()
        val config = json.decodeFromString<AuthConfig>(jsonStr)
        assertEquals("test-client", config.clientId)
        assertEquals("code", config.responseType)
        assertEquals("S256", config.codeChallengeMethod)
    }

    @Test
    fun `AuthConfig should use code and S256 as default values for responseType and codeChallengeMethod`() {
        val config = AuthConfig(
            issuer = "http://test",
            authorizationEndpoint = "http://test/auth",
            tokenEndpoint = "http://test/token",
            userinfoEndpoint = "http://test/userinfo",
            clientId = "test",
            scopes = emptyList(),
        )
        assertEquals("code", config.responseType)
        assertEquals("S256", config.codeChallengeMethod)
        assertEquals(null, config.endSessionEndpoint)
    }

    @Test
    fun `ApiError should survive a serialize-deserialize roundtrip`() {
        val original = ApiError(status = 404, code = "NOT_FOUND", message = "Not found")
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<ApiError>(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun `ApiError should use UNKNOWN_ERROR and a generic message as default values`() {
        val original = ApiError(status = 500)
        assertEquals("UNKNOWN_ERROR", original.code)
        assertEquals("An unexpected error occurred.", original.message)
    }

    @Test
    fun `ApiError should deserialize all fields from JSON correctly`() {
        val jsonStr = """{"status": 401, "code": "UNAUTHORIZED", "message": "Unauthorized"}"""
        val error = json.decodeFromString<ApiError>(jsonStr)
        assertEquals(401, error.status)
        assertEquals("UNAUTHORIZED", error.code)
    }
}
