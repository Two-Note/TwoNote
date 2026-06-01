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
import org.twonote.api.extensions.setSecret
import org.twonote.api.intents.PluginIntent

internal data class JwtClaims(
    val sub: String,
    val name: String? = null,
    val preferredUsername: String? = null,
    val email: String? = null,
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
    )
}

private val tokenJson = Json { ignoreUnknownKeys = true }

internal class LoginViewModel(
    private val kernel: TwoNoteKernel,
    private val authManager: AuthManager,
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
        oidcIssuer = runCatching { authManager.fetchOidcConfig().issuer }.getOrNull()
        val saved = kernel.getSecret<String>("token_response").getOrNull()
        if (saved != null) {
            val tokenResponse = tokenJson.decodeFromString<TokenResponse>(saved)
            val idToken = tokenResponse.idToken ?: tokenResponse.accessToken ?: ""
            val claims = parseJwtClaims(idToken) ?: JwtClaims(sub = "")
            state = LoginState.Received(tokenResponse, claims)
        }
        authCallbacks.collect { intent ->
            if (state is LoginState.Idle) {
                runCatching {
                    state = LoginState.WaitingForCallback
                    val tokenResponse = authManager.processCallback(intent.rawUri)
                    kernel.setSecret("token_response", tokenJson.encodeToString(TokenResponse.serializer(), tokenResponse))
                    kernel.deleteSecret("pkce_verifier")
                    val idToken = tokenResponse.idToken ?: tokenResponse.accessToken ?: ""
                    val claims = parseJwtClaims(idToken) ?: JwtClaims(sub = "")
                    state = LoginState.Received(tokenResponse, claims)
                }.onFailure { e ->
                    state = LoginState.Failed(e.message ?: "Background login failed")
                }
            }
        }
    }

    fun login() {
        scope.launch {
            state = LoginState.WaitingForCallback
            authManager.login().fold(
                onSuccess = { tokenResponse ->
                    kernel.setSecret("token_response", tokenJson.encodeToString(TokenResponse.serializer(), tokenResponse))
                    val idToken = tokenResponse.idToken ?: tokenResponse.accessToken ?: ""
                    val claims = parseJwtClaims(idToken) ?: JwtClaims(sub = "")
                    state = LoginState.Received(tokenResponse, claims)
                },
                onFailure = { error ->
                    state = LoginState.Failed(error.message ?: "Unknown error")
                }
            )
        }
    }

    fun logout() {
        scope.launch {
            kernel.deleteSecret("token_response")
            state = LoginState.Idle
        }
    }

    fun retry() {
        state = LoginState.Idle
    }
}
