package org.twonote.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Represents the OpenID Connect Discovery document returned by an OIDC provider at
 * `{issuer}/.well-known/openid-configuration` (see [RFC 8414](https://www.rfc-editor.org/rfc/rfc8414)).
 *
 * Only the fields required by TwoNote are declared; unknown JSON keys are silently ignored during
 * deserialization (`ignoreUnknownKeys = true` in the HTTP client).
 *
 * @property issuer Canonical identifier of the OIDC provider (e.g. `https://accounts.example.com`).
 * @property authorizationEndpoint URL of the authorization endpoint where the PKCE flow starts.
 * @property tokenEndpoint URL of the token endpoint used to exchange an authorization code for tokens.
 * @property userinfoEndpoint URL of the userinfo endpoint that returns claims about the authenticated user.
 * @property jwksUri URL of the JSON Web Key Set used to verify ID-token signatures.
 * @property endSessionEndpoint Optional URL to initiate RP-initiated logout.
 * @property registrationEndpoint Optional URL for dynamic client registration.
 * @property scopesSupported List of OAuth 2.0 scopes the provider supports.
 * @property responseTypesSupported List of `response_type` values the provider supports.
 * @property grantTypesSupported List of grant types the provider supports.
 * @property idTokenSigningAlgValuesSupported List of JWS algorithms supported for signing ID tokens.
 */
@Serializable
data class OidcDiscovery(
    val issuer: String,
    @SerialName("authorization_endpoint") val authorizationEndpoint: String,
    @SerialName("token_endpoint") val tokenEndpoint: String,
    @SerialName("userinfo_endpoint") val userinfoEndpoint: String,
    @SerialName("jwks_uri") val jwksUri: String,
    @SerialName("end_session_endpoint") val endSessionEndpoint: String? = null,
    @SerialName("registration_endpoint") val registrationEndpoint: String? = null,
    @SerialName("scopes_supported") val scopesSupported: List<String> = emptyList(),
    @SerialName("response_types_supported") val responseTypesSupported: List<String> = emptyList(),
    @SerialName("grant_types_supported") val grantTypesSupported: List<String> = emptyList(),
    @SerialName("id_token_signing_alg_values_supported") val idTokenSigningAlgValuesSupported: List<String> = emptyList(),
)
