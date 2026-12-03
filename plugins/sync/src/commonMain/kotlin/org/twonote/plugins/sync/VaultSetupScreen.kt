package org.twonote.plugins.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.twonote.api.TwoNoteKernel
import org.twonote.api.UIContext
import org.twonote.api.extensions.logD
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
import org.twonote.plugins.sync.crypto.SyncCrypto

/**
 * Screen shown when the E2E vault has not yet been initialised.
 *
 * The user enters a passphrase (and confirms it). A recovery key is generated
 * automatically and must be saved (copy or file download) before the vault can
 * be created.  On submit:
 * 1. An RSA-OAEP key pair is generated.
 * 2. The private key is wrapped with a PBKDF2-derived AES key (passphrase path)
 *    and a second AES key derived from the generated recovery key.
 * 3. The wrapped credentials are persisted via [StateStore] and uploaded to the server.
 * 4. The in-session unlocked private key is stored for immediate use.
 * 5. [onVaultReady] is called so the caller can start [SyncEngine].
 */
@Composable
internal fun VaultSetupScreen(
    viewModel: VaultSetupViewModel,
    @Suppress("UNUSED_PARAMETER") context: UIContext,
    modifier: Modifier = Modifier,
) {
    val state           = viewModel.state.value
    val scope           = rememberCoroutineScope()
    val translations    = rememberPluginTranslations()
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current

    // Hoisted outside the `when` so rememberSaveFileLauncher is called unconditionally
    // (required by ActivityResultRegistry on Android).
    var savedConfirmed   by remember { mutableStateOf(false) }
    var saveFileFeedback by remember { mutableStateOf<String?>(null) }
    var saveFileError    by remember { mutableStateOf(false) }
    val saveFileLauncher = rememberSaveFileLauncher { saved ->
        saveFileError = !saved
        saveFileFeedback = if (saved) {
            translations[I18nKeys.savedToFile]
        } else {
            translations[I18nKeys.saveFailedCopyInstead]
        }
        if (saved) savedConfirmed = true
    }

    Box(
        modifier = modifier.fillMaxSize().padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(40.dp)
                .widthIn(max = 460.dp),
        ) {
            Text(
                text  = translations[I18nKeys.setupEncryption],
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text  = translations[I18nKeys.vaultSetupDescription],
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(24.dp))

            when (val s = state) {
                is VaultSetupState.Idle, is VaultSetupState.Error -> {
                    val recoveryKey = when (s) {
                        is VaultSetupState.Idle  -> s.recoveryKey
                        is VaultSetupState.Error -> s.recoveryKey
                    }

                    var passphrase       by remember { mutableStateOf("") }
                    var confirm          by remember { mutableStateOf("") }

                    // ── Passphrase ─────────────────────────────────────────
                    OutlinedTextField(
                        value         = passphrase,
                        onValueChange = { passphrase = it },
                        label         = { Text(translations[I18nKeys.vaultPassphrase]) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )

                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value         = confirm,
                        onValueChange = { confirm = it },
                        label         = { Text(translations[I18nKeys.confirmPassphrase]) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = confirm.isNotEmpty() && passphrase != confirm,
                        supportingText = if (confirm.isNotEmpty() && passphrase != confirm) {
                            { Text(translations[I18nKeys.passphrasesDoNotMatch], color = MaterialTheme.colorScheme.error) }
                        } else null,
                    )

                    Spacer(Modifier.height(20.dp))

                    // ── Recovery key ───────────────────────────────────────
                    Text(
                        text  = translations[I18nKeys.recoveryKey],
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.Start),
                    )

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text  = translations[I18nKeys.recoveryKeyDescription],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Start),
                    )

                    Spacer(Modifier.height(10.dp))

                    // Recovery key display box
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text       = recoveryKey,
                            style      = MaterialTheme.typography.bodyLarge,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            color      = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Copy + Save to file buttons
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(recoveryKey))
                                saveFileError = false
                                saveFileFeedback = translations[I18nKeys.copiedToClipboard]
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            AppSvgIcon(
                                name = "saved",
                                size = IconSize.SMALL,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(translations[I18nKeys.copy])
                        }

                        OutlinedButton(
                            onClick = {
                                saveFileLauncher.launch(
                                    buildRecoveryKeyFileContent(recoveryKey)
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            AppSvgIcon(
                                name = "openFolder",
                                size = IconSize.SMALL,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(translations[I18nKeys.saveToFile])
                        }
                    }

                    saveFileFeedback?.let { feedback ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text  = feedback,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (saveFileError)
                                MaterialTheme.colorScheme.error
                            else
                                MaterialTheme.colorScheme.primary,
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Confirmation checkbox
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked         = savedConfirmed,
                            onCheckedChange = { savedConfirmed = it },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text  = translations[I18nKeys.recoveryKeySavedConfirm],
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    if (s is VaultSetupState.Error) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text  = s.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Spacer(Modifier.height(24.dp))

                    val canCreate = passphrase.isNotEmpty()
                        && passphrase == confirm
                        && savedConfirmed

                    Button(
                        onClick  = { scope.launch { viewModel.setupVault(passphrase) } },
                        enabled  = canCreate,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text(translations[I18nKeys.createVault])
                    }
                }

                is VaultSetupState.Loading -> {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(translations[I18nKeys.generatingKeys], style = MaterialTheme.typography.bodyMedium)
                }

                is VaultSetupState.Done -> {
                    Text(
                        text  = translations[I18nKeys.vaultReady],
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

private fun buildRecoveryKeyFileContent(recoveryKey: String): String = """
TwoNote Vault Recovery Key
===========================

Recovery Key:  $recoveryKey

===========================

Store this file in a safe place. If you forget your vault passphrase,
you can use this recovery key to regain access to your encrypted notes.
""".trimIndent()

// ── Vault Unlock (returning session) ─────────────────────────────────────────

/**
 * Screen shown when vault credentials exist but the session private key is not yet loaded
 * (i.e. app restarted after vault was set up). The user must re-enter their passphrase to
 * decrypt the private key back into memory.
 */
@Composable
internal fun VaultUnlockScreen(
    viewModel: VaultUnlockViewModel,
    @Suppress("UNUSED_PARAMETER") context: UIContext,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state
    val scope = rememberCoroutineScope()
    val translations = rememberPluginTranslations()

    Box(
        modifier = modifier.fillMaxSize().padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(40.dp)
                .widthIn(max = 420.dp),
        ) {
            Text(
                text  = translations[I18nKeys.unlockYourVault],
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text  = translations[I18nKeys.enterPassphraseToSync],
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(24.dp))

            when (val s = state) {
                is VaultUnlockState.Idle, is VaultUnlockState.Error -> {
                    var passphrase by remember { mutableStateOf("") }

                    OutlinedTextField(
                        value         = passphrase,
                        onValueChange = { passphrase = it },
                        label         = { Text(translations[I18nKeys.vaultPassphrase]) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier  = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError   = s is VaultUnlockState.Error,
                        supportingText = if (s is VaultUnlockState.Error) {
                            { Text(s.message, color = MaterialTheme.colorScheme.error) }
                        } else null,
                    )

                    Spacer(Modifier.height(24.dp))

                    Button(
                        onClick  = { scope.launch { viewModel.unlock(passphrase) } },
                        enabled  = passphrase.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text(translations[I18nKeys.unlock])
                    }
                }

                is VaultUnlockState.Loading -> {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(translations[I18nKeys.unlocking], style = MaterialTheme.typography.bodyMedium)
                }

                is VaultUnlockState.Done -> {
                    Text(
                        text  = translations[I18nKeys.vaultUnlocked],
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

internal sealed class VaultUnlockState {
    object Idle    : VaultUnlockState()
    object Loading : VaultUnlockState()
    object Done    : VaultUnlockState()
    data class Error(val message: String) : VaultUnlockState()
}

internal class VaultUnlockViewModel(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
    private val creds: StateStore.VaultCredentials,
    private val onUnlocked: () -> Unit,
) {
    val state = mutableStateOf<VaultUnlockState>(VaultUnlockState.Idle)

    suspend fun unlock(passphrase: String) {
        kernel.logI("VaultUnlockViewModel: unlock attempt")
        state.value = VaultUnlockState.Loading
        try {
            @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
            fun b64d(s: String): ByteArray = kotlin.io.encoding.Base64.decode(s)
            @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
            fun b64e(b: ByteArray): String = kotlin.io.encoding.Base64.encode(b)

            val salt        = b64d(creds.kdfSalt)
            val wrappingKey = SyncCrypto.deriveWrappingKey(
                passphrase  = passphrase.encodeToByteArray(),
                salt        = salt,
                iterations  = creds.kdfIterations,
            )
            val privDer = SyncCrypto.unwrapPrivateKey(
                wrappedPrivateKey = b64d(creds.encryptedPrivateKey),
                wrappingKeyBytes  = wrappingKey,
            )
            stateStore.unlockSession(b64e(privDer))
            stateStore.saveVaultPrivateKey(b64e(privDer))
            kernel.logI("VaultUnlockViewModel: vault unlocked successfully")
            state.value = VaultUnlockState.Done
            onUnlocked()
        } catch (e: Exception) {
            kernel.logE("VaultUnlockViewModel: unlock failed", e)
            state.value = VaultUnlockState.Error("Wrong passphrase or corrupted vault")
        }
    }
}

// ── VaultSetup ViewModel ─────────────────────────────────────────────────────

internal sealed class VaultSetupState {
    /** Recovery key is generated when the VM is created and carried through all states. */
    data class Idle(val recoveryKey: String) : VaultSetupState()
    object Loading : VaultSetupState()
    object Done    : VaultSetupState()
    data class Error(val message: String, val recoveryKey: String) : VaultSetupState()
}

internal class VaultSetupViewModel(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
    private val api: SyncApiClient,
    private val onVaultReady: (StateStore.VaultCredentials) -> Unit,
) {
    /** Recovery key generated once; survives error retries so the same key is always used. */
    private val generatedRecoveryKey: String = generateRecoveryKey()

    val state = mutableStateOf<VaultSetupState>(VaultSetupState.Idle(generatedRecoveryKey))

    suspend fun setupVault(passphrase: String) {
        kernel.logI("VaultSetupViewModel: setupVault starting")
        state.value = VaultSetupState.Loading
        try {
            val (pubDer, privDer) = SyncCrypto.generateKeyPair()
            kernel.logD("VaultSetupViewModel: key pair generated")

            val salt        = randomBytes(16)
            val iterations  = 200_000
            val wrappingKey = SyncCrypto.deriveWrappingKey(passphrase.encodeToByteArray(), salt, iterations)
            val wrappedPriv = SyncCrypto.wrapPrivateKey(privDer, wrappingKey)

            val recSalt        = randomBytes(16)
            val recWrappingKey = SyncCrypto.deriveWrappingKey(generatedRecoveryKey.encodeToByteArray(), recSalt, iterations)
            val recWrappedPriv = SyncCrypto.wrapPrivateKey(privDer, recWrappingKey)
            kernel.logD("VaultSetupViewModel: keys wrapped")

            @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
            fun b64(b: ByteArray) = kotlin.io.encoding.Base64.encode(b)

            val creds = StateStore.VaultCredentials(
                publicKey                = b64(pubDer),
                encryptedPrivateKey      = b64(wrappedPriv),
                kdfSalt                  = b64(salt),
                kdfIterations            = iterations,
                recoveryEncryptedPrivKey = b64(recWrappedPriv),
                recoveryKdfSalt          = b64(recSalt),
            )

            kernel.logI("VaultSetupViewModel: uploading keys to server")
            api.uploadKeys(
                org.twonote.sync.api.UploadKeysRequest(
                    publicKey                    = creds.publicKey,
                    encryptedPrivateKey          = creds.encryptedPrivateKey,
                    kdfSalt                      = creds.kdfSalt,
                    kdfIterations                = creds.kdfIterations,
                    recoveryEncryptedPrivateKey  = creds.recoveryEncryptedPrivKey,
                    recoveryKdfSalt              = creds.recoveryKdfSalt,
                )
            )
            kernel.logI("VaultSetupViewModel: keys uploaded")

            stateStore.saveVaultCredentials(creds)
            stateStore.unlockSession(b64(privDer))
            stateStore.saveVaultPrivateKey(b64(privDer))
            kernel.logI("VaultSetupViewModel: vault ready, notifying caller")

            state.value = VaultSetupState.Done
            onVaultReady(creds)
        } catch (e: Exception) {
            kernel.logE("VaultSetupViewModel: setupVault failed", e)
            state.value = VaultSetupState.Error(e.message ?: "Setup failed", generatedRecoveryKey)
        }
    }

    private fun randomBytes(n: Int): ByteArray =
        dev.whyoleg.cryptography.random.CryptographyRandom.nextBytes(n)
}

/**
 * Generates a random 128-bit recovery key formatted as 8 groups of 4 uppercase
 * hex characters separated by dashes, e.g. `A1B2-C3D4-E5F6-G7H8-I9J0-K1L2-M3N4-O5P6`.
 *
 * 16 bytes (128 bits) → 32 hex chars → 8 groups of 4.
 */
internal fun generateRecoveryKey(): String {
    val bytes = dev.whyoleg.cryptography.random.CryptographyRandom.nextBytes(16)
    val hex = buildString(32) {
        for (b in bytes) {
            val i = b.toInt() and 0xFF
            append("0123456789ABCDEF"[i ushr 4])
            append("0123456789ABCDEF"[i and 0x0F])
        }
    }
    return hex.chunked(4).joinToString("-")
}

// ── Vault Restore (import existing vault on new device) ───────────────────────

/**
 * Screen shown when the server already has vault keys (set up on another device).
 *
 * The user enters their existing passphrase. The encrypted private key is
 * fetched from the server and decrypted locally, so this device can join the
 * same E2E-encrypted vault without generating a new key pair.
 */
@Composable
internal fun VaultRestoreScreen(
    viewModel: VaultRestoreViewModel,
    @Suppress("UNUSED_PARAMETER") context: UIContext,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state
    val scope = rememberCoroutineScope()
    val translations = rememberPluginTranslations()

    Box(
        modifier = modifier.fillMaxSize().padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(40.dp)
                .widthIn(max = 420.dp),
        ) {
            Text(
                text  = translations[I18nKeys.restoreVaultTitle],
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text  = translations[I18nKeys.restoreVaultDescription],
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(24.dp))

            when (val s = state) {
                is VaultRestoreState.Idle, is VaultRestoreState.Error -> {
                    var passphrase by remember { mutableStateOf("") }

                    OutlinedTextField(
                        value         = passphrase,
                        onValueChange = { passphrase = it },
                        label         = { Text(translations[I18nKeys.vaultPassphrase]) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier  = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError   = s is VaultRestoreState.Error,
                        supportingText = if (s is VaultRestoreState.Error) {
                            { Text(s.message, color = MaterialTheme.colorScheme.error) }
                        } else null,
                    )

                    Spacer(Modifier.height(24.dp))

                    Button(
                        onClick  = { scope.launch { viewModel.restore(passphrase) } },
                        enabled  = passphrase.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text(translations[I18nKeys.restoreVault])
                    }
                }

                is VaultRestoreState.Loading -> {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(translations[I18nKeys.restoring], style = MaterialTheme.typography.bodyMedium)
                }

                is VaultRestoreState.Done -> {
                    Text(
                        text  = translations[I18nKeys.vaultRestored],
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

internal sealed class VaultRestoreState {
    object Idle    : VaultRestoreState()
    object Loading : VaultRestoreState()
    object Done    : VaultRestoreState()
    data class Error(val message: String) : VaultRestoreState()
}

internal class VaultRestoreViewModel(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
    private val api: SyncApiClient,
    private val onVaultReady: (StateStore.VaultCredentials) -> Unit,
) {
    val state = mutableStateOf<VaultRestoreState>(VaultRestoreState.Idle)

    suspend fun restore(passphrase: String) {
        kernel.logI("VaultRestoreViewModel: restore starting")
        state.value = VaultRestoreState.Loading
        try {
            @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
            fun b64d(s: String): ByteArray = kotlin.io.encoding.Base64.decode(s)
            @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
            fun b64e(b: ByteArray): String = kotlin.io.encoding.Base64.encode(b)

            val serverKeys  = api.getUserKeys()
            val salt        = b64d(serverKeys.kdfSalt)
            val wrappingKey = SyncCrypto.deriveWrappingKey(
                passphrase = passphrase.encodeToByteArray(),
                salt       = salt,
                iterations = serverKeys.kdfIterations,
            )
            val privDer = SyncCrypto.unwrapPrivateKey(
                wrappedPrivateKey = b64d(serverKeys.encryptedPrivateKey),
                wrappingKeyBytes  = wrappingKey,
            )
            kernel.logI("VaultRestoreViewModel: private key decrypted")

            val creds = StateStore.VaultCredentials(
                publicKey                = serverKeys.publicKey,
                encryptedPrivateKey      = serverKeys.encryptedPrivateKey,
                kdfSalt                  = serverKeys.kdfSalt,
                kdfIterations            = serverKeys.kdfIterations,
                recoveryEncryptedPrivKey = serverKeys.recoveryEncryptedPrivateKey,
                recoveryKdfSalt          = serverKeys.recoveryKdfSalt,
            )

            stateStore.saveVaultCredentials(creds)
            stateStore.unlockSession(b64e(privDer))
            stateStore.saveVaultPrivateKey(b64e(privDer))
            kernel.logI("VaultRestoreViewModel: vault restored and session unlocked")

            state.value = VaultRestoreState.Done
            onVaultReady(creds)
        } catch (e: Exception) {
            kernel.logE("VaultRestoreViewModel: restore failed", e)
            state.value = VaultRestoreState.Error("Wrong passphrase or restore failed")
        }
    }
}
