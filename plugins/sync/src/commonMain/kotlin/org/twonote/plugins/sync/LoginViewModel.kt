package org.twonote.plugins.sync

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString.Companion.decodeBase64
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.deleteSecret
import org.twonote.api.extensions.getSecret
import org.twonote.api.extensions.logD
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.logW
import org.twonote.api.extensions.setSecret
import org.twonote.api.intents.PluginIntent

internal data class JwtClaims(
    val sub: String,
    val name: String? = null,
    val preferredUsername: String? = null,
    val email: String? = null,
    val exp: Long? = null,
) {
    val displayName: String
        get() = name ?: preferredUsername ?: sub
}

internal sealed interface LoginState {
    data object Idle : LoginState
    data object WaitingForCallback : LoginState
    data class Received(val tokenResponse: TokenResponse, val claims: JwtClaims) : LoginState
    data class Failed(val message: String) : LoginState
}

internal fun parseJwtClaims(jwt: String): JwtClaims? {
    val parts = jwt.split(".")
    if (parts.size != 3) return null
    val payload = parts[1].decodeBase64()?.utf8() ?: return null
    val json = Json.parseToJsonElement(payload).jsonObject
    return JwtClaims(
        sub = json["sub"]?.jsonPrimitive?.content ?: return null,
        name = json["name"]?.jsonPrimitive?.content,
        preferredUsername = json["preferred_username"]?.jsonPrimitive?.content,
        email = json["email"]?.jsonPrimitive?.content,
        exp = json["exp"]?.jsonPrimitive?.content?.toLongOrNull(),
    )
}

private val tokenJson = Json { ignoreUnknownKeys = true }

internal class LoginViewModel(
    private val kernel: TwoNoteKernel,
    private val authManager: AuthManager,
    private val stateStore: StateStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var state by mutableStateOf<LoginState>(LoginState.Idle)
        private set

    var oidcIssuer by mutableStateOf<String?>(null)
        private set

    fun dispose() {
        scope.cancel()
    }

    suspend fun initialize(authCallbacks: SharedFlow<PluginIntent>) {
        kernel.logI("LoginViewModel: initializing")
        oidcIssuer = runCatching { authManager.fetchOidcConfig().issuer }.getOrNull()
        kernel.logD("LoginViewModel: oidcIssuer=$oidcIssuer")
        val saved = kernel.getSecret<String>("token_response").getOrNull()
        if (saved != null) {
            kernel.logI("LoginViewModel: restoring saved token")
            val tokenResponse = tokenJson.decodeFromString<TokenResponse>(saved)
            val idToken = tokenResponse.idToken ?: tokenResponse.accessToken ?: ""
            val claims = parseJwtClaims(idToken) ?: JwtClaims(sub = "")
            // Set Received first so getValidToken() can log the TTL against a known sub.
            state = LoginState.Received(tokenResponse, claims)
            kernel.logI("LoginViewModel: restored session for ${claims.displayName}")
            // Proactively refresh if the token is already expired or near expiry.
            // If refresh fails we drop back to Idle so the user is prompted to re-login
            // rather than silently carrying a dead token that will 401 on every API call.
            val validToken = getValidToken()
            if (validToken == null && tokenResponse.accessToken != null) {
                kernel.logW("LoginViewModel: stored token is expired and could not be refreshed — forcing re-login")
                kernel.deleteSecret("token_response")
                stateStore.clearVaultPrivateKey()
                stateStore.lockSession()
                state = LoginState.Idle
            } else {
                // Auto-unlock the vault if the private key was persisted.
                val savedPriv = stateStore.loadVaultPrivateKey()
                if (!savedPriv.isNullOrBlank()) {
                    kernel.logI("LoginViewModel: auto-unlocking vault from persisted key")
                    stateStore.unlockSession(savedPriv)
                }
            }
        } else {
            kernel.logI("LoginViewModel: no saved token, idle")
        }

        // Force re-login when SyncEngine detects a refresh failure.
        kernel.subscribe<Map<String, String>>("org.twonote.sync.auth_expired") { _ ->
            scope.launch {
                kernel.logI("LoginViewModel: session expired, clearing credentials and returning to Idle")
                kernel.deleteSecret("token_response")
                stateStore.clearVaultPrivateKey()
                stateStore.lockSession()
                state = LoginState.Idle
            }
        }

        authCallbacks.collect { intent ->
            if (state is LoginState.Idle) {
                runCatching {
                    kernel.logI("LoginViewModel: processing auth callback")
                    state = LoginState.WaitingForCallback
                    val tokenResponse = authManager.processCallback(intent.rawUri)
                    saveToken(tokenResponse)
                    kernel.deleteSecret("pkce_verifier")
                    val idToken = tokenResponse.idToken ?: tokenResponse.accessToken ?: ""
                    val claims = parseJwtClaims(idToken) ?: JwtClaims(sub = "")
                    state = LoginState.Received(tokenResponse, claims)
                    kernel.logI("LoginViewModel: login succeeded for ${claims.displayName}")
                }.onFailure { e ->
                    kernel.logE("LoginViewModel: auth callback failed", e)
                    state = LoginState.Failed(e.message ?: "Background login failed")
                }
            }
        }
    }

    fun login() {
        scope.launch {
            kernel.logI("LoginViewModel: login() called")
            state = LoginState.WaitingForCallback
            authManager.login().fold(
                onSuccess = { tokenResponse ->
                    saveToken(tokenResponse)
                    val idToken = tokenResponse.idToken ?: tokenResponse.accessToken ?: ""
                    val claims = parseJwtClaims(idToken) ?: JwtClaims(sub = "")
                    state = LoginState.Received(tokenResponse, claims)
                    kernel.logI("LoginViewModel: login succeeded for ${claims.displayName}")
                },
                onFailure = { error ->
                    kernel.logE("LoginViewModel: login failed", error)
                    state = LoginState.Failed(error.message ?: "Unknown error")
                }
            )
        }
    }

    fun logout() {
        scope.launch {
            kernel.logI("LoginViewModel: logout()")
            kernel.deleteSecret("token_response")
            stateStore.clearVaultPrivateKey()
            stateStore.lockSession()
            state = LoginState.Idle
        }
    }

    fun retry() {
        state = LoginState.Idle
    }

    /**
     * Returns a valid access token, proactively refreshing it if it is within 60 seconds
     * of expiry.  Returns null if no token is stored, if the token is expired with no
     * refresh token, or if the refresh request itself fails.
     *
     * Logs the expiry window and every refresh attempt so token lifecycle is observable
     * in the log — useful when testing whether refresh actually fires.
     */
    internal suspend fun getValidToken(): String? {
        val raw = kernel.getSecret<String>("token_response").getOrNull() ?: return null
        val tokenResponse = try {
            tokenJson.decodeFromString<TokenResponse>(raw)
        } catch (_: Exception) { return null }

        val accessToken  = tokenResponse.idToken ?: tokenResponse.accessToken ?: return null
        if (!accessToken.contains(".")) {
            kernel.logW("getValidToken: stored token is opaque (not a JWT) — forcing re-login")
            kernel.publishEvent(SyncEngine.AUTH_EXPIRED_EVENT, emptyMap<String, String>())
            return null
        }
        val expiresAt    = tokenResponse.expiresAt
        val nowMs        = kotlin.time.Clock.System.now().toEpochMilliseconds()

        if (expiresAt != null) {
            val ttlSec = (expiresAt - nowMs) / 1000
            kernel.logD("getValidToken: token TTL=${ttlSec}s (expires_at=$expiresAt now=$nowMs)")
        } else {
            kernel.logD("getValidToken: token has no expiresAt — treating as unexpired")
        }

        if (expiresAt == null || nowMs < expiresAt - REFRESH_BUFFER_MS) {
            return accessToken
        }

        // Token is expired or within the refresh buffer — attempt silent refresh.
        val refreshToken = tokenResponse.refreshToken
        if (refreshToken == null) {
            kernel.logW("getValidToken: token expired and no refresh_token stored")
            return null
        }

        return try {
            kernel.logI("getValidToken: access token expiring in ${(expiresAt - nowMs) / 1000}s, refreshing via refresh_token")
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
                expiresAt    = newExpiresAt,
            )
            saveToken(withExpiry)
            kernel.logI("getValidToken: token refreshed successfully, new TTL=${(newExpiresAt - nowMs) / 1000}s")
            withExpiry.idToken ?: withExpiry.accessToken
        } catch (e: Exception) {
            // Check if the token was already refreshed by another coroutine while we were waiting on the mutex lock
            val currentRaw = kernel.getSecret<String>("token_response").getOrNull()
            if (currentRaw != null && currentRaw != raw) {
                val currentResp = try { tokenJson.decodeFromString<TokenResponse>(currentRaw) } catch (_: Exception) { null }
                val currentExp = currentResp?.expiresAt
                if (currentExp != null && nowMs < currentExp - REFRESH_BUFFER_MS) {
                    kernel.logI("getValidToken: token was already refreshed by another coroutine, using new token")
                    return currentResp.idToken ?: currentResp.accessToken
                }
            }

            kernel.logE("getValidToken: refresh failed — forcing re-login", e)
            kernel.publishEvent(SyncEngine.AUTH_EXPIRED_EVENT, emptyMap<String, String>())
            null
        }
    }

    /**
     * Stamps [expiresAt] on [tokenResponse] (so expiry can be checked without the OIDC
     * provider) and persists the full response to the secret store.
     *
     * Always call this instead of writing "token_response" directly so the timestamp is
     * never missing.
     */
    internal suspend fun saveToken(tokenResponse: TokenResponse) {
        val nowMs = kotlin.time.Clock.System.now().toEpochMilliseconds()
        val tokenToParse = tokenResponse.idToken ?: tokenResponse.accessToken ?: ""
        val claims = parseJwtClaims(tokenToParse)
        val expiresAt = if (claims?.exp != null) {
            claims.exp * 1000L
        } else {
            nowMs + (tokenResponse.expiresIn ?: 3600) * 1000L
        }
        val withExpiry = tokenResponse.copy(
            expiresAt = expiresAt
        )
        kernel.setSecret("token_response", tokenJson.encodeToString(TokenResponse.serializer(), withExpiry))
    }

    companion object {
        private const val REFRESH_BUFFER_MS = TOKEN_REFRESH_BUFFER_MS
    }
}
