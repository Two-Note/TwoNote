package org.twonote.plugins.sync

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import org.twonote.api.extensions.logI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
import org.twonote.components.ToolbarButton


@AutoPlugin
class SyncPlugin : Plugin {
    override val metadata = PluginMeta(
        name = "Sync",
        description = "Syncs files across all devices",
        namespace = "org.twonote.sync",
        version = "1.0.0",
        capabilities = listOf(
            "org.twonote.ui.open",
            "org.twonote.io.workspace.*",
        ),
        dependencies = listOf("org.twonote.ui@^1.0.0"),
        publishedEvents = listOf("file_changed"),
        subscribedEvents = listOf("file_changed"),
        contracts = listOf(org.twonote.api.contracts.CoreContracts.SYNC_PROVIDER),
    )

    private val _authCallbacks = MutableSharedFlow<PluginIntent>(replay = 1)
    val authCallbacks: SharedFlow<PluginIntent> = _authCallbacks.asSharedFlow()

    // Plugin-level scope — lives for the entire app session.
    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Long-lived objects created once in load() and shared across every popup open.
    // Using lateinit avoids null-checks everywhere; they are always initialised before
    // any UI is shown because load() completes before UI slots are registered.
    private lateinit var stateStore: StateStore
    private lateinit var noteIndex: NoteIndex
    private lateinit var authManager: AuthManager
    private lateinit var loginVm: LoginViewModel

    private var syncEngine: SyncEngine? = null

    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.logI("SyncPlugin loading")

        // ── 1. OAuth callback intent handler ──────────────────────────────────
        kernel.registerIntentHandler { intent ->
            _authCallbacks.tryEmit(intent)
            kernel.publishEvent("org.twonote.sync.auth.redirect", intent)
            true
        }

        // ── 2. Initialise long-lived objects ──────────────────────────────────
        stateStore = StateStore(kernel)
        noteIndex = NoteIndex(kernel)
        authManager = AuthManager(kernel)
        loginVm = LoginViewModel(kernel, authManager, stateStore)

        // initialize() suspends indefinitely listening to the authCallbacks flow;
        // run it in the plugin scope so it outlives any individual popup session.
        pluginScope.launch { loginVm.initialize(authCallbacks) }

        // Start SyncEngine automatically when logged in
        pluginScope.launch {
            snapshotFlow { loginVm.state }.collect { state ->
                if (state is LoginState.Received) {
                    if (syncEngine == null) {
                        kernel.logI("SyncPlugin: user is logged in, starting SyncEngine")
                        syncEngine = SyncEngine(
                            kernel = kernel,
                            stateStore = stateStore,
                            noteIndex = noteIndex,
                            deviceId = "device-web-${kernel.hashCode()}",
                            authManager = authManager,
                        ).also { it.start() }
                    }
                } else if (state is LoginState.Idle || state is LoginState.Failed) {
                    if (syncEngine != null) {
                        kernel.logI("SyncPlugin: user logged out or session invalid, stopping SyncEngine")
                        syncEngine?.stop()
                        syncEngine = null
                    }
                }
            }
        }

        kernel.logI("SyncPlugin loaded")

        // ── 3. Register settings schema ───────────────────────────────────────
        kernel.registerSettingSchema(
            SettingsSchema(
                pluginNamespace = "org.twonote.sync",
                localizedPluginName = localized(I18nKeys.pluginName),
                entries = listOf(
                    SchemaEntry(
                        key = SYNC_SERVER_URL_KEY,
                        displayName = "Sync Server URL",
                        type = SettingType.STRING,
                        description = "Base URL of the TwoNote sync server",
                        uiHint = UIHint.TEXT_FIELD,
                        defaultValue = DEFAULT_SYNC_SERVER_URL,
                        localizedDisplayName = localized(I18nKeys.syncServerUrl),
                        localizedDescription = localized(I18nKeys.syncServerUrlDescription),
                    )
                )
            )
        )

        // ── 4. Add button to sidebar ───────────────────────────────────────────
        kernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.ui",
            action = "open",
            payload = mapOf(
                "slot" to CoreUISlots.TOOLBAR_BOTTOM,
                "id" to "twonote-sync-toolbar-button",
                "factory" to PluginUIFactory { ctx ->
                    CompositionLocalProvider(value = LocalAppKernel provides kernel) {
                        val scope = rememberCoroutineScope()
                        val translations = rememberPluginTranslations()
                        ToolbarButton(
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
                                                    SyncPopup(
                                                        kernel = kernel,
                                                        loginVm = loginVm,
                                                        stateStore = stateStore,
                                                        noteIndex = noteIndex,
                                                        onEngineStart = { store, index, token ->
                                                            // Managed automatically by SyncPlugin scope now.
                                                        },
                                                        onSyncNow = { syncEngine?.syncNow() },
                                                        isSyncing = syncEngine?.isSyncing?.collectAsState()?.value
                                                            ?: false,
                                                        context = ctx,
                                                    )
                                                }
                                            },
                                            "payload" to mapOf(
                                                "title" to localized(I18nKeys.syncTitle)
                                            )
                                        )
                                    )
                                }
                            },
                            iconName = "account",
                            tooltip = translations[I18nKeys.syncTitle],
                        )
                    }
                }
            )
        )
    }
}
