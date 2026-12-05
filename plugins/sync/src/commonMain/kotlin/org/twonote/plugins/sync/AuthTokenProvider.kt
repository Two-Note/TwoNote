package org.twonote.plugins.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.getSecret
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.logW
import org.twonote.api.extensions.setSecret

private val tokenJson = Json { ignoreUnknownKeys = true }

/**
 * Provides valid OIDC bearer tokens for sync operations, transparently refreshing
 * tokens within [TOKEN_REFRESH_BUFFER_MS] of expiry under a [Mutex] to prevent
 * concurrent refresh races.
 */
internal class AuthTokenProvider(
    private val kernel: TwoNoteKernel,
    private val authManager: AuthManager,
) {
    private val refreshMutex = Mutex()

    /**
     * Returns a valid access/ID JWT, refreshing it first if needed.
     * Returns `null` (and publishes [SyncEngine.AUTH_EXPIRED_EVENT]) if no token is
     * stored or if the refresh token is missing/expired/revoked.
     */
    suspend fun getValidToken(): String? = refreshMutex.withLock {
        val raw = kernel.getSecret<String>("token_response").getOrNull() ?: return null
        val tokenResponse = try {
            tokenJson.decodeFromString(TokenResponse.serializer(), raw)
        } catch (_: Exception) {
            return null
        }

        val accessToken = tokenResponse.idToken ?: tokenResponse.accessToken ?: return null
        if (!accessToken.contains(".")) {
            kernel.logW("AuthTokenProvider: stored token is opaque (not a JWT) — forcing re-login")
            kernel.publishEvent(SyncEngine.AUTH_EXPIRED_EVENT, emptyMap<String, String>())
            return null
        }

        val expiresAt = tokenResponse.expiresAt
        val nowMs = kotlin.time.Clock.System.now().toEpochMilliseconds()
        if (expiresAt == null || nowMs < expiresAt - TOKEN_REFRESH_BUFFER_MS) {
            return accessToken
        }

        val refreshToken = tokenResponse.refreshToken
        if (refreshToken == null) {
            kernel.logW("AuthTokenProvider: token expired and no refresh_token stored — forcing re-login")
            kernel.publishEvent(SyncEngine.AUTH_EXPIRED_EVENT, emptyMap<String, String>())
            return null
        }

        return try {
            kernel.logI("AuthTokenProvider: access token expiring, refreshing via refresh_token")
            val newToken = authManager.refreshAccessToken(refreshToken)
            val tokenToParse = newToken.idToken ?: newToken.accessToken ?: ""
            val claims = parseJwtClaims(tokenToParse)
            val newExpiresAt = if (claims?.exp != null) {
                claims.exp * 1000L
            } else {
                nowMs + (newToken.expiresIn ?: 3600) * 1000L
            }
            val withExpiry = newToken.copy(
                refreshToken = newToken.refreshToken ?: tokenResponse.refreshToken,
                expiresAt = newExpiresAt,
            )
            kernel.setSecret("token_response", tokenJson.encodeToString(TokenResponse.serializer(), withExpiry))
            kernel.logI("AuthTokenProvider: token refreshed, new expiry in ${(newExpiresAt - nowMs) / 1000}s")
            withExpiry.idToken ?: withExpiry.accessToken
        } catch (e: Exception) {
            kernel.logE("AuthTokenProvider: token refresh failed — forcing re-login", e)
            kernel.publishEvent(SyncEngine.AUTH_EXPIRED_EVENT, emptyMap<String, String>())
            null
        }
    }
}
