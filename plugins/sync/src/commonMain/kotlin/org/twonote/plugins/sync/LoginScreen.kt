package org.twonote.plugins.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.twonote.api.UIContext
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
import org.twonote.components.ButtonType
import org.twonote.components.TwoNoteButton

@Composable
internal fun LoginScreen(
    viewModel: LoginViewModel,
    @Suppress("UNUSED_PARAMETER") context: UIContext,
    // Vault state and navigation callbacks — null when not yet known (not logged in).
    vaultStatus: VaultStatus? = null,
    onSetupVault: (() -> Unit)? = null,
    onUnlockVault: (() -> Unit)? = null,
    onSyncNow: (() -> Unit)? = null,
    isSyncing: Boolean = false,
) {
    val state      = viewModel.state
    val oidcIssuer = viewModel.oidcIssuer
    val translations = rememberPluginTranslations()

    // LoginViewModel is plugin-level and must not be disposed when this
    // composable leaves the composition (popup closed / screen switched).

    Box(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(40.dp)
                .widthIn(max = 400.dp)
        ) {
            Text(
                text = if (state is LoginState.Received) {
                    translations[I18nKeys.signedInAs, state.claims.displayName]
                } else {
                    translations[I18nKeys.signInToSync]
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(32.dp))

            when (val s = state) {
                is LoginState.Received -> {
                    // ── Vault action ─────────────────────────────────────────
                    when (vaultStatus) {
                        VaultStatus.NO_VAULT -> {
                            Button(
                                onClick  = { onSetupVault?.invoke() },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text(translations[I18nKeys.setupEncryption])
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text  = translations[I18nKeys.encryptionDescription],
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        VaultStatus.LOCKED -> {
                            Button(
                                onClick  = { onUnlockVault?.invoke() },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text(translations[I18nKeys.unlockVault])
                            }
                        }
                        VaultStatus.UNLOCKED -> {
                            Text(
                                text  = translations[I18nKeys.syncActive],
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick  = { onSyncNow?.invoke() },
                                enabled  = !isSyncing,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                if (isSyncing) {
                                    CircularProgressIndicator(
                                        modifier    = Modifier.size(18.dp),
                                        color       = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(translations[I18nKeys.syncing])
                                } else {
                                    AppSvgIcon(
                                        name     = "synchronized",
                                        size     = IconSize.SMALL,
                                        tint     = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(translations[I18nKeys.syncNow])
                                }
                            }
                        }
                        null -> {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(
                        onClick  = { viewModel.logout() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(translations[I18nKeys.signOut])
                    }
                }

                is LoginState.Failed -> {
                    Text(
                        translations[I18nKeys.signInFailed],
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        s.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Spacer(Modifier.height(16.dp))
                    TwoNoteButton(text = translations[I18nKeys.tryAgain], onClick = { viewModel.retry() })
                }

                else -> {
                    if (state is LoginState.WaitingForCallback) {
                        Button(
                            onClick = {},
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            enabled = false,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier    = Modifier.size(24.dp),
                                color       = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        }
                    } else {
                        TwoNoteButton(
                            text = translations[I18nKeys.signInWithOidc],
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            onClick  = { viewModel.login() }
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp))
            Spacer(Modifier.height(16.dp))
            Text(
                text  = translations[I18nKeys.oidcServerStatus, oidcIssuer ?: translations[I18nKeys.connecting]],
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}
