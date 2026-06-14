package org.twonote.plugins.sync

import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import dev.whyoleg.cryptography.random.CryptographyRandom
import io.ktor.http.Url

internal sealed class AuthorizationResult {
    data class Success(val code: String, val state: String) : AuthorizationResult()
    data class Error(val error: String, val description: String?) : AuthorizationResult()
}

internal fun parseAuthorizationCallback(urlStr: String): AuthorizationResult {
    return try {
        // Ktor's Url parser handles schemes, hosts, paths, and query decoding perfectly
        val url = Url(urlStr)
        val parameters = url.parameters

        // 1. Check for OAuth errors
        val error = parameters["error"]
        if (error != null) {
            return AuthorizationResult.Error(error, parameters["error_description"])
        }

        // 2. Extract code and state
        val code = parameters["code"]
        val state = parameters["state"]

        if (!code.isNullOrEmpty() && !state.isNullOrEmpty()) {
            AuthorizationResult.Success(code, state)
        } else {
            AuthorizationResult.Error("missing_parameters", "The URL is missing the required code or state.")
        }
    } catch (e: Exception) {
        AuthorizationResult.Error("parsing_exception", e.message ?: "Unknown parsing error")
    }
}
/**
 * Generates a PKCE `code_verifier` as per RFC 7636 §4.1.
 *
 * 32 random bytes encoded as URL-safe Base64 without padding (≈ 43 characters).
 *
 * The verifier **must** be kept on the client and sent during the token exchange.
 */
internal fun generateCodeVerifier(): String =
    CryptographyRandom.nextBytes(32).toByteString().base64Url().trimEnd('=')

/**
 * Derives the PKCE `code_challenge` from a [verifier] using S256 (RFC 7636 §4.2):
 * `BASE64URL(SHA-256(ASCII(code_verifier)))`.
 *
 * This is what gets sent to the authorization server — never the verifier itself.
 */
internal fun generateCodeChallenge(verifier: String): String =
    verifier.encodeUtf8().sha256().base64Url().trimEnd('=')

/** Generates a random opaque `state` value for CSRF protection. */
internal fun generateState(): String =
    CryptographyRandom.nextBytes(16).toByteString().base64Url().trimEnd('=')

