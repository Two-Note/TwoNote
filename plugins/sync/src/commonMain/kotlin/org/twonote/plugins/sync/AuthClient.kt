package org.twonote.plugins.sync

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.deleteSecret
import org.twonote.api.extensions.getSecret
import org.twonote.api.extensions.openBrowserWithRedirect
import org.twonote.api.extensions.setSecret
import org.twonote.sync.api.AuthConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Standard OIDC Well-Known Discovery response.
 * See https://openid.net/specs/openid-connect-discovery-1_0.html
 */
@Serializable
internal data class OidcWellKnown(
    @SerialName("issuer") val issuer: String,
    @SerialName("authorization_endpoint") val authorizationEndpoint: String,
    @SerialName("token_endpoint") val tokenEndpoint: String,
    @SerialName("userinfo_endpoint") val userinfoEndpoint: String? = null,
    @SerialName("end_session_endpoint") val endSessionEndpoint: String? = null,
)

@Serializable
internal data class TokenResponse(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("id_token") val idToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Int? = null,
    /**
     * Absolute epoch-millisecond timestamp at which [accessToken] expires.
     * Not returned by the OIDC provider — computed and stored by the client
     * when the token is first saved (or refreshed).
     */
    @SerialName("expires_at") val expiresAt: Long? = null,
    /** OAuth error code, present when the authorization server returns an error. */
    @SerialName("error") val error: String? = null,
    /** Human-readable description of the error. */
    @SerialName("error_description") val errorDescription: String? = null,
)

/**
 * Orchestrates the OIDC login flow.
 */
internal class AuthManager(private val kernel: TwoNoteKernel) {
    private val refreshMutex = Mutex()
    private val httpClient = HttpClient {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 15000
            connectTimeoutMillis = 15000
            socketTimeoutMillis = 15000
        }
    }

    internal suspend fun fetchOidcConfig(): AuthConfig {
        return fetchOidcConfig(serverBaseUrl = kernel.getServerUrl())
    }

    internal suspend fun fetchOidcConfig(serverBaseUrl: String): AuthConfig {
        val oidcIssuer = kernel.getOidcIssuerUrl()
        if (oidcIssuer != null) {
            return fetchOidcConfigFromIssuer(oidcIssuer)
        }
        return fetchOidcConfigFromServer(serverBaseUrl)
    }

    private suspend fun fetchOidcConfigFromIssuer(issuer: String): AuthConfig {
        val clientId = kernel.getOidcClientId()
            ?: throw Exception(
                "OIDC issuer URL is set but no client ID is configured. " +
                    "Set the '$OIDC_CLIENT_ID_KEY' setting in the sync plugin settings."
            )

        val wellKnownUrl = "${issuer.trimEnd('/')}/.well-known/openid-configuration"
        val body = httpClient.get(wellKnownUrl).bodyAsText()
        val discovery = Json.decodeFromString<OidcWellKnown>(body)
        val scopes = kernel.getOidcScopes()

        return AuthConfig(
            issuer = discovery.issuer,
            authorizationEndpoint = discovery.authorizationEndpoint,
            tokenEndpoint = discovery.tokenEndpoint,
            userinfoEndpoint = discovery.userinfoEndpoint ?: discovery.issuer,
            endSessionEndpoint = discovery.endSessionEndpoint,
            clientId = clientId,
            scopes = scopes,
        )
    }

    private suspend fun fetchOidcConfigFromServer(serverBaseUrl: String): AuthConfig {
        val body = httpClient.get("$serverBaseUrl/api/auth/config").bodyAsText()
        return Json.decodeFromString<AuthConfig>(body)
    }

    /**
     * Start the OIDC login flow.
     */
    suspend fun login(): Result<TokenResponse> {
        val config = runCatching { fetchOidcConfig() }.getOrElse {
            return Result.failure(Exception("Could not reach backend: ${it.message}"))
        }

        val codeVerifier = generateCodeVerifier()
        val state = generateState()
        val authUrl = buildAuthUrl(config, codeVerifier, state)

        // Save PKCE verifier for later exchange in case the app restarts
        kernel.setSecret("pkce_verifier", codeVerifier)

        val result = kernel.openBrowserWithRedirect(openUrl = authUrl)

        return result.mapCatching { callbackUrl ->
            processCallback(callbackUrl)
        }.also {
            kernel.deleteSecret("pkce_verifier")
        }
    }

     /**
       * Processes a callback URL and exchanges the code for a token.
       */
     suspend fun processCallback(callbackUrl: String): TokenResponse {
         val authResult = parseAuthorizationCallback(callbackUrl)
         return when (authResult) {
             is AuthorizationResult.Success -> {
                val config = fetchOidcConfig()
                val codeVerifier = kernel.getSecret<String>("pkce_verifier").getOrNull()

                 // For well-formed redirects from the auth flow, the PKCE verifier should be saved.
                 // If it's missing, either the auth flow wasn't properly initiated, or the app restarted
                 // between the redirect and callback processing. In this case, we cannot safely exchange
                 // the code for a token without the verifier (required by PKCE spec).
                 if (codeVerifier == null) {
                     throw Exception(
                         "Session expired. Please start the sign-in process again by clicking 'Sign in with OIDC'."
                     )
                 }

                 exchangeCodeForToken(config, authResult.code, codeVerifier, callbackUrl)
             }
             is AuthorizationResult.Error -> throw Exception("${authResult.error}: ${authResult.description}")
         }
     }

    private suspend fun exchangeCodeForToken(config: AuthConfig, code: String, codeVerifier: String, originalRedirectUri: String): TokenResponse {
        // We need to extract the base redirect URI that the kernel used.
        // On Android it might be twonote://... on JVM http://...
        // The easiest way is to pass the one we got back, but stripped of params.
        val redirectUri = originalRedirectUri.substringBefore("?")

        val response: TokenResponse = httpClient.submitForm(
            url = config.tokenEndpoint,
            formParameters = parameters {
                append("grant_type", "authorization_code")
                append("code", code)
                append("redirect_uri", redirectUri)
                append("client_id", config.clientId)
                append("code_verifier", codeVerifier)
            }
        ).body()

        if (response.error != null) {
            throw Exception("Token exchange failed: ${response.error} – ${response.errorDescription ?: "no description"}")
        }

        return response
    }

    /**
     * Exchanges a refresh token for a new access token (and possibly a new refresh token).
     *
     * Throws if the refresh token is expired or revoked — the caller should handle this by
     * clearing the stored session and prompting the user to log in again.
     */
    suspend fun refreshAccessToken(refreshToken: String): TokenResponse = refreshMutex.withLock {
        val config = fetchOidcConfig()
        val response: TokenResponse = httpClient.submitForm(
            url = config.tokenEndpoint,
            formParameters = parameters {
                append("grant_type", "refresh_token")
                append("refresh_token", refreshToken)
                append("client_id", config.clientId)
                append("scope", config.scopes.joinToString(" "))
            }
        ).body()

        if (response.error != null) {
            throw Exception("Token refresh failed: ${response.error} – ${response.errorDescription ?: "no description"}")
        }
        if (response.accessToken == null) {
            throw Exception("Token refresh returned no access_token")
        }
        return response
    }
}

/**
 * Builds the authorization request URL from server-provided [config] and client-generated
 * PKCE values.
 *
 * **No** `redirect_uri` is included — the kernel / platform layer injects the correct
 * platform-specific URI when handling
 * [org.twonote.api.extensions.openBrowserWithRedirect].
 */
internal fun buildAuthUrl(config: AuthConfig, codeVerifier: String, state: String): String {
    val codeChallenge = generateCodeChallenge(codeVerifier)
    return buildString {
        append(config.authorizationEndpoint)
        append("?response_type=${config.responseType}")
        append("&client_id=${config.clientId}")
        append("&scope=${config.scopes.joinToString("+")}")
        append("&state=$state")
        append("&code_challenge=$codeChallenge")
        append("&code_challenge_method=${config.codeChallengeMethod}")
        append("&audience=${config.clientId}")
    }
}
