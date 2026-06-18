package org.twonote.auth

import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Generates a cryptographically random URL-safe Base64 string.
 *
 * Used internally to produce PKCE code verifiers and opaque `state` values.
 *
 * @param length The number of random bytes to generate before Base64 encoding.
 *   The resulting string will be longer than [length] due to encoding overhead.
 * @return A URL-safe, padding-free Base64 string.
 */
fun generateRandomString(length: Int): String {
    val bytes = ByteArray(length)
    SecureRandom().nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

/**
 * Generates a PKCE `code_verifier` as specified in
 * [RFC 7636 §4.1](https://www.rfc-editor.org/rfc/rfc7636#section-4.1).
 *
 * The verifier is 32 random bytes encoded as URL-safe Base64 (≈ 43 characters),
 * which falls within the required 43–128 character range.
 *
 * @return A high-entropy, URL-safe string to be kept secret by the client.
 */
fun generateCodeVerifier(): String = generateRandomString(32)

/**
 * Derives a PKCE `code_challenge` from a [verifier] using the `S256` method
 * ([RFC 7636 §4.2](https://www.rfc-editor.org/rfc/rfc7636#section-4.2)).
 *
 * ```
 * code_challenge = BASE64URL(SHA-256(ASCII(code_verifier)))
 * ```
 *
 * @param verifier The code verifier produced by [generateCodeVerifier].
 * @return The URL-safe, padding-free Base64 encoding of the SHA-256 digest.
 */
fun generateCodeChallenge(verifier: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

/**
 * URL-encodes [value] using UTF-8, suitable for embedding in query strings.
 *
 * @param value The raw string to encode.
 * @return The percent-encoded representation of [value].
 */
fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)
