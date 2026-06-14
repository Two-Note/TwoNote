package org.twonote.plugins.sync

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import org.twonote.api.TwoNoteKernel
import org.twonote.api.UIContext
import org.twonote.api.extensions.getSecret
import org.twonote.api.intents.PluginIntent
import org.twonote.sync.api.UserKeysResponse

/**
 * Screens that can be shown inside the sync popup.
 * Navigation is driven by explicit user actions — vault screens never appear
 * automatically after sign-in so the user always sees the "Signed in" view first.
 */
private enum class PopupScreen { LOGIN, VAULT_SETUP, VAULT_UNLOCK }

/**
 * Top-level composable for the sync popup.
 *
 * Receives long-lived objects from [SyncPlugin] so state survives popup
 * open/close cycles (the composable may be remounted but the objects are not
 * re-created).
 *
 * Navigation:
 * - [PopupScreen.LOGIN]        — always the first screen; shows sign-in or account info
 * - [PopupScreen.VAULT_SETUP]  — user explicitly taps "Set up vault"
 * - [PopupScreen.VAULT_UNLOCK] — user explicitly taps "Unlock vault"
 */
@Composable
internal fun SyncPopup(
    kernel: TwoNoteKernel,
    loginVm: LoginViewModel,
    stateStore: StateStore,
    noteIndex: NoteIndex,
    onEngineStart: (StateStore, NoteIndex, String) -> Unit,
    onSyncNow: () -> Unit,
    isSyncing: Boolean,
    context: UIContext,
) {
    // Vault creds are loaded once after login and kept across recompositions.
    var vaultCreds by remember { mutableStateOf<StateStore.VaultCredentials?>(null) }
    var vaultChecked by remember { mutableStateOf(false) }

    // Explicit navigation — vault screens only shown when user taps a button.
    var screen by remember { mutableStateOf(PopupScreen.LOGIN) }

    // Load vault state whenever we enter the Received login state.
    LaunchedEffect(loginVm.state) {
        if (loginVm.state is LoginState.Received) {
            vaultCreds   = stateStore.loadVaultCredentials()
            vaultChecked = true
            val token = loginVm.getValidToken()
            // If the vault appears locked (local creds exist but no session key in memory),
            // cross-check with the server.  If the server has no keys for the current user
            // the local vault belongs to a different account — clear it so the user can set
            // up a fresh vault with their own passphrase.
            // Any error (401 expired token, network failure, …) is silently ignored so we
            // never clear the vault based on a transient failure.
            if (vaultCreds != null && stateStore.loadSessionPrivateKey() == null && token != null) {
                val serverUrl = kernel.getServerUrl()
                if (serverUrl.isNotEmpty()) {
                    val api = SyncApiClient(baseUrl = serverUrl, token = token)
                    val keysResult = runCatching { api.getUserKeysOrNull() }
                    if (keysResult.isSuccess && keysResult.getOrNull() == null) {
                        // HTTP 404 — server has no keys for this user → stale/wrong-user vault.
                        stateStore.clearVaultState()
                        noteIndex.clear()
                        vaultCreds = null
                    }
                }
            }
            // Also handle already-unlocked session (e.g. popup re-opened after vault unlock
            // while the sessionReady LaunchedEffect has already fired once).
            if (token != null && stateStore.loadSessionPrivateKey() != null) {
                onEngineStart(stateStore, noteIndex, token)
            }
        } else {
            vaultChecked = false
            screen = PopupScreen.LOGIN   // reset navigation on sign-out
        }
    }

    when (screen) {

        PopupScreen.LOGIN -> {
            val vaultStatus = when {
                !vaultChecked                                        -> null
                vaultCreds == null                                   -> VaultStatus.NO_VAULT
                stateStore.loadSessionPrivateKey() == null           -> VaultStatus.LOCKED
                else                                                 -> VaultStatus.UNLOCKED
            }
            LoginScreen(
                viewModel     = loginVm,
                context       = context,
                vaultStatus   = vaultStatus,
                onSetupVault  = { screen = PopupScreen.VAULT_SETUP },
                onUnlockVault = { screen = PopupScreen.VAULT_UNLOCK },
                onSyncNow     = onSyncNow,
                isSyncing     = isSyncing,
            )
        }

        PopupScreen.VAULT_SETUP -> {
            val token     by produceState<String?>(null) { value = loginVm.getValidToken() }
            val serverUrl by produceState("")            { value = kernel.getServerUrl() }

            if (serverUrl.isNotEmpty() && token != null) {
                val api = remember(serverUrl, token) {
                    SyncApiClient(baseUrl = serverUrl, token = token!!)
                }

                // Check whether the server already has keys for this user.
                // null = still loading; UserKeysResponse = existing keys; sentinel Unit = no keys.
                var keysCheck by remember { mutableStateOf<Any?>(null) }
                LaunchedEffect(api) {
                    keysCheck = api.getUserKeysOrNull() ?: Unit
                }

                when (val check = keysCheck) {
                    null -> {
                        // Still checking — show a neutral loading indicator.
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    is UserKeysResponse -> {
                        // Server already has keys → restore on this device.
                        val restoreVm = remember(api) {
                            VaultRestoreViewModel(
                                kernel       = kernel,
                                stateStore   = stateStore,
                                api          = api,
                                onVaultReady = { creds ->
                                    vaultCreds = creds
                                    screen = PopupScreen.LOGIN
                                },
                            )
                        }
                        VaultRestoreScreen(viewModel = restoreVm, context = context)
                    }
                    else -> {
                        // No keys on server → create a new vault.
                        val vaultVm = remember(api) {
                            VaultSetupViewModel(
                                kernel       = kernel,
                                stateStore   = stateStore,
                                api          = api,
                                onVaultReady = { creds ->
                                    vaultCreds = creds
                                    screen = PopupScreen.LOGIN
                                    // Engine start is handled by LaunchedEffect(sessionReady).
                                },
                            )
                        }
                        VaultSetupScreen(viewModel = vaultVm, context = context)
                    }
                }
            }
        }

        PopupScreen.VAULT_UNLOCK -> {
            val creds = vaultCreds
            if (creds != null) {
                val unlockVm = remember(creds) {
                    VaultUnlockViewModel(
                        kernel     = kernel,
                        stateStore = stateStore,
                        creds      = creds,
                        onUnlocked = {
                            screen = PopupScreen.LOGIN
                        },
                    )
                }
                // Engine start is handled by LaunchedEffect(sessionReady) at the top of SyncPopup.
                VaultUnlockScreen(viewModel = unlockVm, context = context)
            } else {
                // Creds disappeared — go back to login.
                LaunchedEffect(Unit) { screen = PopupScreen.LOGIN }
            }
        }
    }
}

// ── Helpers ───────────────────────────────────────────────────────────────────

internal enum class VaultStatus { NO_VAULT, LOCKED, UNLOCKED }

private val popupJson = Json { ignoreUnknownKeys = true }

internal suspend fun loadToken(kernel: TwoNoteKernel): String? {
    val raw = kernel.getSecret<String>("token_response").getOrNull() ?: return null
    return runCatching {
        val tokenResponse = popupJson.decodeFromString(TokenResponse.serializer(), raw)
        val token = tokenResponse.idToken ?: tokenResponse.accessToken
        if (token?.contains(".") == true) token else null
    }.getOrNull()
}
