package org.twonote.plugins.sync

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import org.twonote.api.CoreUISlots
import org.twonote.api.LocalAppKernel
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.registerIntentHandler
import org.twonote.api.extensions.registerSettingSchema
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.SchemaEntry
import org.twonote.api.models.SettingType
import org.twonote.api.models.SettingsSchema
import org.twonote.api.models.UIHint
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.intents.PluginIntent
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize

/**
 * Plugin responsible for cross-device sync and authentication.
 *
 * On boot ([load]) it wires up three things:
 *
 * 1. **Intent handler** — intercepts deep-links whose path starts with `/callback`
 *    (OAuth redirect-URIs routed by the kernel) and both emits them onto [authCallbacks]
 *    and re-broadcasts them as the `org.twonote.sync.auth.redirect` kernel event so
 *    other plugins may also react.
 *
 * 2. **`version` capability** — exposes build metadata to other plugins via
 *    `org.twonote.sync.version`.
 *
     * 3. **Settings schema** — exposes the `server_url` setting so users can configure
     *    the sync server base URL from the settings UI.
     * 4. **UI slot** — registers [LoginScreen] in the `center` slot of the UI plugin,
 *    injecting this plugin's [TwoNoteKernel] (via [LocalAppKernel]) and the
 *    [authCallbacks] flow so the screen can observe incoming OAuth callbacks directly.
 */
@AutoPlugin
class SyncPlugin : Plugin {
    override val metadata = PluginMeta(
        name = "Sync",
        description = "Syncs files across all devices",
        namespace = "org.twonote.sync",
        version = "1.0.0",
        capabilities = listOf("org.twonote.ui.open"),
        dependencies = listOf("org.twonote.ui@^1.0.0"),
    )

    /**
     * Hot flow of incoming OAuth callback intents.
     *
     * `replay = 1` ensures a subscriber that joins *after* the callback was dispatched
     * (e.g. [LoginScreen] on a fresh page-reload) still receives it immediately.
     *
     * Fed by the [load] intent handler; consumed by [LoginScreen].
     */
    private val _authCallbacks = MutableSharedFlow<PluginIntent>(replay = 1)
    val authCallbacks: SharedFlow<PluginIntent> = _authCallbacks.asSharedFlow()

    /**
     * Bootstraps the plugin after all declared dependencies are active.
     *
     * @param kernel A namespaced kernel proxy scoped to `org.twonote.sync`.
     */
    override suspend fun load(kernel: TwoNoteKernel) {
        // ── 1. OAuth callback intent handler ──────────────────────────────────
        // On web, the page reloads after the OAuth redirect, so the callback
        // arrives via PluginManager → handle_intent. We store it with replay=1
        // so LoginScreen receives it even if it mounts after the intent was
        // dispatched (page-reload case).
        kernel.registerIntentHandler { intent ->
            _authCallbacks.tryEmit(intent)
            kernel.publishEvent("org.twonote.sync.auth.redirect", intent)
            true
        }



        // ── 3. Register settings schema ───────────────────────────────────────
        // Exposes the sync and OIDC server settings so they appear in the settings UI.
        kernel.registerSettingSchema(
            SettingsSchema(
                pluginNamespace = "org.twonote.sync",
                entries = listOf(
                    SchemaEntry(
                        key = SYNC_SERVER_URL_KEY,
                        type = SettingType.STRING,
                        description = "Base URL of the TwoNote sync server",
                        uiHint = UIHint.TEXT_FIELD,
                        defaultValue = DEFAULT_SYNC_SERVER_URL,
                    ),
                    SchemaEntry(
                        key = OIDC_ISSUER_URL_KEY,
                        type = SettingType.STRING,
                        description = "OIDC issuer for direct discovery (leave empty to use sync server's config)",
                        uiHint = UIHint.TEXT_FIELD,
                        defaultValue = "",
                    ),
                    SchemaEntry(
                        key = OIDC_CLIENT_ID_KEY,
                        type = SettingType.STRING,
                        description = "OAuth client ID (required when OIDC issuer URL is set)",
                        uiHint = UIHint.TEXT_FIELD,
                        defaultValue = "",
                    ),
                    SchemaEntry(
                        key = OIDC_SCOPES_KEY,
                        type = SettingType.STRING,
                        description = "Comma-separated OIDC scopes",
                        uiHint = UIHint.TEXT_FIELD,
                        defaultValue = DEFAULT_OIDC_SCOPES,
                    ),
                )
            )
        )


        // ── 4. Add button to sidebar ───────────────────────────────────────
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.TOOLBAR_BOTTOM,
                "id" to "twonote-sync-toolbar-button",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        val scope = rememberCoroutineScope()
                        IconButton(
                            onClick = {
                                scope.launch {
                                    kernel.sendRequest<Boolean>(
                                        targetNamespace = "org.twonote.ui",
                                        action = "open",
                                        payload = mapOf(
                                            "slot" to CoreUISlots.POPUP,
                                            "id" to "twonote-sync-popup",
                                            "factory" to PluginUIFactory { ctx ->
                                                CompositionLocalProvider(LocalAppKernel provides kernel) {
                                                    val authManager = remember { AuthManager(kernel) }
                                                    val viewModel = remember { LoginViewModel(kernel, authManager) }
                                                    LaunchedEffect(Unit) { viewModel.initialize(authCallbacks) }
                                                    LoginScreen(
                                                        viewModel = viewModel,
                                                        context = ctx
                                                    )
                                                }
                                            },
                                            "payload" to mapOf("title" to "Sign in to sync")
                                        )
                                    )
                                }
                            },
                            shape = RoundedCornerShape(percent = 20)
                        ) {
                            AppSvgIcon(
                                name = "account",
                                size = IconSize.LARGE_DESKTOP,
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            )
        )



    }
}