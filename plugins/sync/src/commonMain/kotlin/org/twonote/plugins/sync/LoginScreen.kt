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

@Composable
internal fun LoginScreen(
    viewModel: LoginViewModel,
    @Suppress("UNUSED_PARAMETER") context: UIContext,
) {
    val state = viewModel.state
    val oidcIssuer = viewModel.oidcIssuer

    DisposableEffect(Unit) {
        onDispose { viewModel.dispose() }
    }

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
                    "Signed in as ${(state as LoginState.Received).claims.displayName}"
                } else {
                    "Sign in to sync your notes"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(32.dp))

            when (val s = state) {
                is LoginState.Received -> {
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(onClick = { viewModel.logout() }) {
                        Text("Sign out")
                    }
                }

                is LoginState.Failed -> {
                    Text(
                        "Sign in failed",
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
                    Button(onClick = { viewModel.retry() }) {
                        Text("Try again")
                    }
                }

                else -> {
                    Button(
                        modifier = Modifier.height(48.dp),
                        enabled = state != LoginState.WaitingForCallback,
                        onClick = { viewModel.login() }
                    ) {
                        if (state is LoginState.WaitingForCallback) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Sign in with OIDC")
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp))
            Spacer(Modifier.height(16.dp))
            Text(
                text = "OIDC Server:" + oidcIssuer ?: "Connecting...",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}
