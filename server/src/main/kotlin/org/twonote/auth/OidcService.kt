package org.twonote.auth

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.twonote.models.OidcDiscovery

/**
 * Bootstraps the connection to an OpenID Connect provider by fetching and caching its
 * [discovery document](https://openid.net/specs/openid-connect-discovery-1_0.html).
 *
 * The discovery document is fetched **synchronously** at construction time via [runBlocking] so
 * that the rest of the application can rely on [discovery] being available immediately after
 * the service is created.  If the provider is unreachable the constructor will throw.
 *
 * The [httpClient] instance is intentionally kept open so it can be reused for subsequent
 * requests (e.g. token-endpoint calls in [org.twonote.routes.AuthRoutes]).
 *
 * @param issuerUrl The base URL of the OIDC provider, e.g. `https://accounts.example.com`.
 *   The discovery document is fetched from `{issuerUrl}/.well-known/openid-configuration`.
 */
class OidcService(issuerUrl: String) {

    /**
     * Shared Ktor HTTP client configured with JSON content-negotiation.
     *
     * Reuse this instance for all outbound HTTP calls to avoid creating unnecessary connections.
     */
    val httpClient: HttpClient = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
    }

    /**
     * The OIDC provider's discovery document, fetched once at startup from
     * `{issuerUrl}/.well-known/openid-configuration`.
     *
     * Contains all endpoint URLs and capabilities advertised by the provider.
     */
    val discovery: OidcDiscovery = runBlocking {
        httpClient.get("$issuerUrl/.well-known/openid-configuration").body()
    }
}
