package org.twonote.sync.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Configuration payload sent to the client application so it can initiate an OAuth 2.0
 * [PKCE](https://www.rfc-editor.org/rfc/rfc7636) authorization flow without hard-coding any
 * provider-specific URLs.
 *
 * The client fetches this from `GET /auth/config` and uses the values to:
 * 1. Generate its own `code_verifier` / `code_challenge` pair.
 * 2. Redirect the user to [authorizationEndpoint] with the required parameters.
 * 3. Exchange the returned authorization code at [tokenEndpoint].
 *
 * **Redirect URI**: each platform supplies its own redirect URI at runtime.
 * - JVM/Desktop → loopback HTTP server (`http://127.0.0.1:43123/…`)
 * - Android → custom scheme deep-link (`twonote://sync/callback`)
 * - Web → current page URL handled by the SPA
 *
 * The server's own `/auth/dev/callback` URI is **not** the client redirect URI; it is used only
 * for the server-side dev login convenience endpoint and must never be used in client-initiated
 * authorization requests.
 *
 * @property issuer Canonical issuer URL of the OIDC provider.
 * @property authorizationEndpoint URL the client must redirect the user to in order to start login.
 * @property tokenEndpoint URL the client uses to exchange the authorization code for tokens.
 * @property userinfoEndpoint URL the client can call (with an access token) to retrieve user claims.
 * @property endSessionEndpoint Optional URL to initiate logout at the OIDC provider.
 * @property clientId The registered OAuth 2.0 client identifier.
 * @property scopes The OAuth 2.0 scopes the client should request (e.g. `["openid", "profile", "email"]`).
 * @property responseType The OAuth 2.0 response type; always `"code"` for the authorization-code flow.
 * @property codeChallengeMethod The PKCE challenge method; always `"S256"` (SHA-256).
 */
@Serializable
data class AuthConfig(
    /**
     * Canonical issuer URL of the OIDC provider.
     */
    val issuer: String,

    /**
     * URL the client must redirect the user to in order to start login.
     */
    @SerialName("authorization_endpoint") val authorizationEndpoint: String,

    /**
     * URL the client uses to exchange the authorization code for tokens.
     */
    @SerialName("token_endpoint") val tokenEndpoint: String,

    /**
     * URL the client can call (with an access token) to retrieve user claims.
     */
    @SerialName("userinfo_endpoint") val userinfoEndpoint: String,

    /**
     * Optional URL to initiate logout at the OIDC provider.
     */
    @SerialName("end_session_endpoint") val endSessionEndpoint: String? = null,

    /**
     * The registered OAuth 2.0 client identifier.
     */
    @SerialName("client_id") val clientId: String,


    /**
     * The OAuth 2.0 scopes the client should request (e.g. `["openid", "profile", "email"]`).
     */
    val scopes: List<String>,

    /**
     * The OAuth 2.0 response type; always `"code"` for the authorization-code flow.
     */
    @SerialName("response_type") val responseType: String = "code",

    /**
     * The PKCE challenge method; always `"S256"` (SHA-256).
     */
    @SerialName("code_challenge_method") val codeChallengeMethod: String = "S256",
)
