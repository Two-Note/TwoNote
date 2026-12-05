package org.twonote.plugins.sync

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.logD
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.logW
import org.twonote.api.models.FileEvent

/**
 * Core sync orchestrator.
 *
 * Sync modes:
 * - **Periodic (30 s)** — pull-only: fetches server updates and writes files locally.
 * - **file_changed event** — push-only: syncs the changed note or workspace files.
 * - **syncNow() / manual** — full: pull then push for every note + workspace files.
 *
 * All sync operations are serialized via [syncMutex] and reuse a single shared [SyncApi]
 * instance for the engine's lifetime.
 */
internal class SyncEngine(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
    private val noteIndex: NoteIndex,
    private val deviceId: String,
    authManager: AuthManager,
    private val tokenProvider: AuthTokenProvider = AuthTokenProvider(kernel, authManager),
    apiOverride: SyncApi? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val syncMutex = Mutex()

    private val sharedHttpClient = if (apiOverride == null) SyncApiClient.createDefaultHttpClient() else null
    private val api: SyncApi = apiOverride ?: SyncApiClient(
        baseUrlProvider = { kernel.getServerUrl() },
        tokenProvider = { tokenProvider.getValidToken() ?: throw AuthRequiredException() },
        http = sharedHttpClient!!,
        ownsHttpClient = false,
    )

    private val _isSyncing = MutableStateFlow(false)
    /** Emits `true` while a sync cycle is running. Collect in UI to show a spinner. */
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    @kotlin.concurrent.Volatile
    private var pendingFullSync = false

    private val snapshots = SnapshotManager(kernel, stateStore, noteIndex)
    private val workspaceSyncManager = WorkspaceSyncManager(kernel, stateStore)
    private val workspaceBootstrap = WorkspaceBootstrap(kernel, stateStore, noteIndex)
    private val discoveryService = NoteDiscoveryService(kernel, stateStore, noteIndex)
    private val noteCoordinator = NoteSyncCoordinator(kernel, stateStore, noteIndex, snapshots, deviceId)

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    fun start() {
        scope.launch { kernel.logI("SyncEngine started (deviceId=$deviceId)") }

        kernel.subscribe<FileEvent>("file_changed") { event ->
            if (event.source == "org.twonote.sync") return@subscribe
            when (event.action) {
                "write", "create", "rename" -> scope.launch { handleLocalChange(event.path) }
                "delete" -> if (isNoteFile(event.path)) scope.launch { handleLocalDelete(event.path) }
            }
        }

        scope.launch {
            val intervalMs = stateStore.loadSyncInterval(30) * 1000L
            kernel.logD("Sync interval: ${intervalMs / 1000}s")
            while (isActive) {
                runSyncAll(pullOnly = true)
                delay(intervalMs)
            }
        }
    }

    fun stop() {
        scope.launch { kernel.logI("SyncEngine stopped") }
        scope.cancel()
        sharedHttpClient?.close()
        noteCoordinator.clearAllDocuments()
        workspaceBootstrap.resetSessionCache()
    }

    // ── Public sync trigger ───────────────────────────────────────────────────

    /** Full sync (pull + push). Safe to call from any thread. */
    fun syncNow() {
        scope.launch { runSyncAll(pullOnly = false) }
    }

    internal suspend fun runSyncAll(pullOnly: Boolean) {
        if (!_isSyncing.compareAndSet(expect = false, update = true)) {
            if (!pullOnly) {
                pendingFullSync = true
                kernel.logD("runSyncAll(pullOnly=false): sync already running, queuing follow-up full sync")
            } else {
                kernel.logD("runSyncAll(pullOnly=true): already running, skipping")
            }
            return
        }
        try {
            syncMutex.withLock {
                if (tokenProvider.getValidToken() == null) {
                    kernel.logW("runSyncAll: no valid token, skipping cycle")
                    return@withLock
                }

                kernel.logD("runSyncAll(pullOnly=$pullOnly): starting")
                workspaceBootstrap.runMigrations { noteCoordinator.evictDocument(it) }
                val workspaceId = workspaceBootstrap.ensureWorkspace(api)
                if (workspaceId == null) {
                    kernel.logW("runSyncAll: no workspaceId after ensureWorkspace — aborting")
                    return@withLock
                }

                val vaultCreds = stateStore.loadVaultCredentials()
                if (vaultCreds == null || stateStore.loadSessionPrivateKey() == null) {
                    kernel.logW("runSyncAll: vault not set up or locked — skipping note & file sync")
                    return@withLock
                }

                val indexedPaths = noteIndex.allPaths()
                val discoveredPaths = discoveryService.discoverWorkspaceNotes()
                discoveryService.discoverServerNotes(workspaceId, api) { noteCoordinator.evictDocument(it) }

                val indexedAfterDiscovery = noteIndex.allPaths()
                val deletedByServer = indexedPaths - indexedAfterDiscovery
                val allPaths = (indexedAfterDiscovery + ((discoveredPaths ?: emptySet()) - deletedByServer)).toSet()
                kernel.logD(
                    "runSyncAll: ${allPaths.size} note(s) to sync " +
                        "(indexed=${indexedAfterDiscovery.size}, discovered=${discoveredPaths?.size ?: "n/a"}, " +
                        "deletedByServer=${deletedByServer.size})"
                )

                val deletedThisCycle = mutableSetOf<String>()
                if (discoveredPaths != null) {
                    for (path in indexedPaths) {
                        if (path !in discoveredPaths) {
                            try {
                                noteCoordinator.handleLocalDelete(path, api)
                                deletedThisCycle.add(path)
                            } catch (e: Exception) {
                                kernel.logE("runSyncAll: failed to propagate deletion of $path", e)
                            }
                        }
                    }
                }

                for (path in allPaths - deletedThisCycle) {
                    try {
                        noteCoordinator.syncNote(path, workspaceId, vaultCreds, api, pullOnly = pullOnly)
                    } catch (e: Throwable) {
                        when (e) {
                            is CancellationException -> throw e
                            is WorkspaceAccessException -> throw e
                            is NoteKeyUnavailableException ->
                                kernel.logW("syncNote: skipping $path this cycle — ${e.message}")
                            else -> {
                                kernel.logE("syncNote failed for $path", e)
                                kernel.publishEvent(
                                    "org.twonote.sync.error",
                                    mapOf("path" to path, "error" to (e.message ?: "unknown")),
                                )
                            }
                        }
                    }
                }

                if (discoveredPaths != null) {
                    try {
                        workspaceSyncManager.syncWorkspaceFiles(workspaceId, api, vaultCreds, pullOnly = pullOnly)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        kernel.logE("syncWorkspaceFiles: failed", e)
                    }
                }

                kernel.logD("runSyncAll(pullOnly=$pullOnly): done")
            }
        } catch (e: Throwable) {
            when (e) {
                is CancellationException -> throw e
                is WorkspaceAccessException -> {
                    kernel.logW("runSyncAll: 403 access denied — resetting stale workspace state")
                    workspaceBootstrap.resetWorkspaceState { noteCoordinator.clearAllDocuments() }
                }
                is AuthRequiredException ->
                    kernel.logW("runSyncAll: auth required — skipping cycle")
                else -> throw e
            }
        } finally {
            _isSyncing.value = false
            if (pendingFullSync) {
                pendingFullSync = false
                scope.launch { runSyncAll(pullOnly = false) }
            }
        }
    }

    private suspend fun handleLocalChange(path: String) = syncMutex.withLock {
        if (tokenProvider.getValidToken() == null) return@withLock
        val vaultCreds = stateStore.loadVaultCredentials() ?: return@withLock
        val workspaceId = stateStore.loadWorkspaceId() ?: return@withLock

        if (!isNoteFile(path)) {
            kernel.logD("handleLocalChange: binary file changed, triggering workspace file sync: $path")
            try {
                workspaceSyncManager.syncWorkspaceFiles(workspaceId, api, vaultCreds, pullOnly = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                kernel.logE("handleLocalChange: workspace file sync failed for $path", e)
            }
            return@withLock
        }

        try {
            noteCoordinator.syncNote(path, workspaceId, vaultCreds, api, pullOnly = false)
        } catch (e: Throwable) {
            when (e) {
                is CancellationException -> throw e
                is WorkspaceAccessException ->
                    workspaceBootstrap.resetWorkspaceState { noteCoordinator.clearAllDocuments() }
                is NoteKeyUnavailableException ->
                    kernel.logW("handleLocalChange: skipping $path — ${e.message}")
                else -> kernel.logE("handleLocalChange: syncNote failed for $path", e)
            }
        }
    }

    private suspend fun handleLocalDelete(path: String) = syncMutex.withLock {
        if (tokenProvider.getValidToken() == null) return@withLock
        try {
            noteCoordinator.handleLocalDelete(path, api)
        } catch (_: WorkspaceAccessException) {
            workspaceBootstrap.resetWorkspaceState { noteCoordinator.clearAllDocuments() }
        }
    }

    private class AuthRequiredException : Exception("No valid auth token available")

    companion object {
        /** Event published when the refresh token is expired/missing; LoginViewModel listens. */
        const val AUTH_EXPIRED_EVENT = "org.twonote.sync.auth_expired"
    }
}

/** Returns true for any file that should be synced as a CRDT note (not a binary blob). */
internal fun isNoteFile(name: String): Boolean = name.endsWith(".md")
