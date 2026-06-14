package org.twonote.plugins.sync

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.getSecret
import org.twonote.api.extensions.logD
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.setSecret
import org.twonote.api.DefaultFileSystem
import org.twonote.api.HostEnv
import org.twonote.api.listAsync
import org.twonote.api.readAsync
import org.twonote.api.writeAsync
import org.twonote.api.deleteAsync
import org.twonote.api.extensions.logW
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileEvent
import org.twonote.plugins.sync.crdt.NoteDocument
import org.twonote.plugins.sync.parser.TwoNoteParser
import org.twonote.plugins.sync.parser.TwoNoteSerializer
import org.twonote.plugins.sync.crypto.SyncCrypto

private val tokenJson = Json { ignoreUnknownKeys = true }

/**
 * Core sync loop.
 *
 * Sync modes:
 * - **Periodic (30 s)** — pull-only: fetches server updates, writes files locally. No push.
 * - **file_changed event** — push-only: reads the changed file, pushes delta to server.
 * - **syncNow() / manual** — full: pull then push for every note + workspace files.
 *
 * **Lifecycle**: call [start] once the vault is set up and the user is logged in.
 * Call [stop] to cancel all coroutines cleanly.
 */
internal class SyncEngine(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
    private val noteIndex: NoteIndex,
    private val deviceId: String,
    private val authManager: AuthManager,
) {
    private val scope     = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val syncMutex = Mutex()

    private val _isSyncing = MutableStateFlow(false)
    /** Emits `true` while a sync cycle is running. Collect in UI to show a spinner. */
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    // In-memory CRDT documents, keyed by noteId.
    private val documents = mutableMapOf<String, NoteDocument>()

    // Consecutive decryption-failure counter, keyed by noteId.
    // Incremented each time decryptNote throws for a note; reset when a note is wiped.
    // When the count reaches 2, the server note is deleted to break a corrupted-key loop
    // (e.g. a wrong key was previously uploaded by this device during a race condition).
    private val decryptionFailureCount = mutableMapOf<String, Int>()

    // Cached: true after ensureWorkspace confirms a valid workspace ID.
    // Avoids re-calling listWorkspaces() on every periodic cycle.
    // Not annotated @Volatile — serialized by _isSyncing.compareAndSet in runSyncAll.
    private var workspaceConfirmed = false

    private val snapshots            = SnapshotManager(kernel, stateStore, noteIndex)
    private val workspaceSyncManager = WorkspaceSyncManager(kernel, stateStore)

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    fun start() {
        scope.launch { kernel.logI("SyncEngine started (deviceId=$deviceId)") }

        // file_changed → push that file immediately (push-only, no pull).
        // Ignore events that originated from the sync engine itself (pull writes)
        // to prevent self-triggering push cycles.
        kernel.subscribe<FileEvent>("file_changed") { event ->
            if (event.source == "org.twonote.sync") return@subscribe
            when (event.action) {
                "write", "create", "rename" -> scope.launch { handleLocalChange(event.path) }
                "delete" -> if (isNoteFile(event.path)) scope.launch { handleLocalDelete(event.path) }
            }
        }

        // Periodic poll → pull-only (fetch server changes, no local push)
        scope.launch {
            val intervalMs = stateStore.loadSyncInterval(30) * 1000L
            kernel.logD("Sync interval: ${intervalMs / 1000}s")
            while (isActive) {
                runPullAll()
                delay(intervalMs)
            }
        }
    }

    fun stop() {
        scope.launch { kernel.logI("SyncEngine stopped") }
        scope.cancel()
        documents.clear()
        workspaceConfirmed = false
    }

    // ── Public sync trigger ───────────────────────────────────────────────────

    /** Full sync (pull + push). Safe to call from any thread. */
    fun syncNow() {
        scope.launch { runSyncAll(pullOnly = false) }
    }

    /** Pull-only cycle: fetches server changes, no local push. Used by periodic timer. */
    private suspend fun runPullAll() = runSyncAll(pullOnly = true)

    private suspend fun runSyncAll(pullOnly: Boolean) {
        if (!_isSyncing.compareAndSet(expect = false, update = true)) {
            kernel.logD("runSyncAll(pullOnly=$pullOnly): already running, skipping")
            return
        }
        try {
            kernel.logD("runSyncAll(pullOnly=$pullOnly): starting")
            runMigrations()
            ensureWorkspace()
            val workspaceId = stateStore.loadWorkspaceId()
            if (workspaceId == null) {
                kernel.logW("runSyncAll: no workspaceId after ensureWorkspace — aborting")
                return
            }
            // Union persisted index with live workspace scan AND server discovery
            // so new devices pick up all server-side notes on first sync.
            // null = workspace directory does not exist yet (no workspace opened).
            val indexedPaths    = noteIndex.allPaths()
            val discoveredPaths = discoverWorkspaceNotes()
            discoverServerNotes(workspaceId)
            // Re-read index after server discovery — may have removed server-deleted entries.
            val indexedAfterDiscovery = noteIndex.allPaths()
            // Paths removed from the index by discoverServerNotes (server-deleted notes).
            // discoveredPaths was captured before those files were deleted from disk, so we
            // must explicitly exclude them — otherwise syncNote fires and hits 409 on re-register.
            val deletedByServer = indexedPaths - indexedAfterDiscovery
            val allPaths = (indexedAfterDiscovery + ((discoveredPaths ?: emptySet()) - deletedByServer)).toSet()
            kernel.logD("runSyncAll: ${allPaths.size} note(s) to sync (indexed=${indexedAfterDiscovery.size}, discovered=${discoveredPaths?.size ?: "n/a"}, deletedByServer=${deletedByServer.size})")

            // Propagate local deletions: notes that were previously indexed but whose
            // file is now absent from disk were deleted (via app or externally via adb/shell).
            // Push the deletion to the server so other devices pick it up.
            // Skip entirely when the workspace directory doesn't exist (discoveredPaths == null):
            // a missing workspace means no workspace is open, NOT that all notes were deleted.
            val deletedThisCycle = mutableSetOf<String>()
            if (discoveredPaths != null) {
                for (path in indexedPaths) {
                    if (path !in discoveredPaths) {
                        try {
                            handleLocalDelete(path)
                            deletedThisCycle.add(path)
                        } catch (e: Exception) {
                            kernel.logE("runSyncAll: failed to propagate deletion of $path", e)
                        }
                    }
                }
            }

            for (path in allPaths - deletedThisCycle) {
                try {
                    syncNote(path, pullOnly = pullOnly)
                } catch (e: NoteKeyUnavailableException) {
                    kernel.logW("syncNote: skipping $path this cycle — ${e.message}")
                } catch (e: WorkspaceAccessException) {
                    throw e  // propagate to outer handler — abort the cycle
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Catch Throwable (not just Exception): in Kotlin/WasmJS, OPFS and WebCrypto
                    // DOM exceptions are wrapped as kotlin.Throwable, not kotlin.Exception.
                    // Catching only Exception would let them escape and abort the entire cycle,
                    // silently skipping all remaining notes.
                    kernel.logE("syncNote failed for $path", e)
                    kernel.publishEvent("org.twonote.sync.error", mapOf("path" to path, "error" to (e.message ?: "unknown")))
                }
            }

            // Sync binary workspace files — skip when no workspace dir exists yet.
            if (discoveredPaths != null) {
                syncWorkspaceFiles(workspaceId, pullOnly = pullOnly)
            }

            kernel.logD("runSyncAll(pullOnly=$pullOnly): done")
        } catch (e: WorkspaceAccessException) {
            // 403 on a workspace or note operation: the stored workspace/note IDs belong to a
            // different user. Reset all state so the next cycle re-discovers from scratch.
            kernel.logW("runSyncAll: 403 access denied — resetting stale workspace state (user changed?)")
            resetWorkspaceState()
        } finally {
            _isSyncing.value = false
        }
    }

    /**
     * Lists all note files at the workspace root.
     * Returns `null` when the workspace directory does not exist (no workspace opened yet).
     * Returns an empty set when the directory exists but contains no note files.
     * The distinction matters: a missing directory must NOT trigger deletion propagation.
     */
    private suspend fun discoverWorkspaceNotes(): Set<String>? {
        return try {
            val paths = kernel.sendRequest<List<String>>("org.twonote.io", "workspace.listRecursive", org.twonote.api.models.FileOperation(".")).getOrThrow()
            paths.filter { isNoteFile(it) }.toSet()
        } catch (e: Exception) {
            kernel.logD("discoverWorkspaceNotes: workspace directory not found or error — ${e.message}")
            null
        }
    }

    /**
     * Fetches the server note list and:
     * - Registers unknown non-deleted notes in the local [NoteIndex].
     * - For notes marked as deleted on server: deletes the local file (if present) and
     *   removes them from the index so they stop appearing in the UI.
     */
    private suspend fun discoverServerNotes(workspaceId: String) {
        val token     = loadToken() ?: return
        val serverUrl = kernel.getServerUrl()
        val api       = SyncApiClient(baseUrl = serverUrl, token = token)
        try {
            val serverNotes = api.listNotes(workspaceId)
            var newCount     = 0
            var deletedCount = 0
            for (note in serverNotes) {
                if (note.deleted) {
                    // Note was soft-deleted on server — propagate deletion locally.
                    val hadEntry = noteIndex.noteIdForPath(note.path) != null
                    if (hadEntry) {
                        noteIndex.removeByPath(note.path)
                        documents.remove(note.noteId)
                        stateStore.clearNoteState(note.noteId)
                        // Delete local file; ignore if already gone.
                        try {
                            DefaultFileSystem.deleteAsync(HostEnv.defaultWorkspaceDir / note.path)
                        } catch (_: Exception) { }
                        deletedCount++
                        kernel.logI("discoverServerNotes: ${note.path} deleted on server, removed locally")
                    }
                    // If !hadEntry: this device never had this note — nothing to clean up.
                } else {
                    if (noteIndex.noteIdForPath(note.path) == null) {
                        // Create a 0-byte stub so the note appears in the UI immediately.
                        // Real content is written by syncNote pull phase if the server has deltas.
                        // Only add to the NoteIndex after the stub is written successfully — if
                        // the workspace directory doesn't exist yet, skip indexing rather than
                        // leaving a stale entry that the next cycle will treat as a local delete.
                        try {
                            DefaultFileSystem.writeAsync(HostEnv.defaultWorkspaceDir / note.path, ByteArray(0))
                            noteIndex.put(note.path, note.noteId)
                            newCount++
                            kernel.logI("discoverServerNotes: registered ${note.path} → ${note.noteId}")
                        } catch (e: Exception) {
                            kernel.logW("discoverServerNotes: skipping ${note.path} — could not create stub: ${e.message}")
                        }
                    }
                }
            }
            // Secondary removal: notes that are in the local index but absent from
            // the server listing entirely (deleted on server without the deleted flag,
            // e.g. server running old code, or note purged from DB). Server listing
            // is authoritative — if a note is gone, remove it locally.
            val serverPaths = serverNotes.map { it.path }.toSet()
            for (path in noteIndex.allPaths()) {
                if (path !in serverPaths) {
                    val noteId = noteIndex.noteIdForPath(path) ?: continue
                    noteIndex.removeByPath(path)
                    documents.remove(noteId)
                    stateStore.clearNoteState(noteId)
                    deletedCount++
                    kernel.logI("discoverServerNotes: $path absent from server listing, removing locally")
                    try {
                        DefaultFileSystem.deleteAsync(HostEnv.defaultWorkspaceDir / path)
                    } catch (_: Exception) {
                        // File already gone — fine.
                    }
                }
            }
            if (newCount > 0)
                kernel.logI("discoverServerNotes: registered $newCount new note(s) from server")
            if (deletedCount > 0)
                kernel.logI("discoverServerNotes: propagated $deletedCount deletion(s) from server")
            if (newCount == 0 && deletedCount == 0)
                kernel.logD("discoverServerNotes: no changes from server")
        } catch (e: SyncApiException) {
            if (e.statusCode == 403) {
                kernel.logW("discoverServerNotes: 403 — workspace belongs to a different user")
                throw WorkspaceAccessException()
            }
            kernel.logW("discoverServerNotes: failed — ${e::class.simpleName}: ${e.message}")
        } catch (e: Exception) {
            // WasmJS: typed catch for SyncApiException is unreliable in coroutines —
            // the typed clause may fall through here. Re-check status code via cast.
            val apiEx = e as? SyncApiException
            if (apiEx?.statusCode == 403) {
                kernel.logW("discoverServerNotes: 403 — workspace belongs to a different user")
                throw WorkspaceAccessException()
            }
            kernel.logW("discoverServerNotes: failed — ${e::class.simpleName}: ${e.message}")
        } finally {
            api.close()
        }
    }

    // ── Local change → push ───────────────────────────────────────────────────

    private suspend fun handleLocalChange(path: String) {
        if (!isNoteFile(path)) {
            kernel.logD("handleLocalChange: binary file changed, triggering workspace file sync: $path")
            val workspaceId = stateStore.loadWorkspaceId()
            if (workspaceId != null) syncWorkspaceFiles(workspaceId, pullOnly = false)
            return
        }
        kernel.logD("handleLocalChange: $path")
        syncNote(path, pullOnly = false)
    }

    /** Called when a note file is deleted locally. Soft-deletes it on the server. */
    private suspend fun handleLocalDelete(path: String) {
        kernel.logI("handleLocalDelete: $path")
        val noteId = noteIndex.noteIdForPath(path)
        if (noteId == null) {
            kernel.logW("handleLocalDelete: $path not in noteIndex, nothing to delete on server")
            return
        }
        val token = loadToken()
        if (token == null) { kernel.logW("handleLocalDelete: no token, aborting"); return }

        val serverUrl = kernel.getServerUrl()
        val api = SyncApiClient(baseUrl = serverUrl, token = token)
        try {
            val deletedOnServer = api.deleteNote(noteId)
            noteIndex.removeByPath(path)
            documents.remove(noteId)
            stateStore.clearNoteState(noteId)
            if (deletedOnServer) {
                kernel.logI("handleLocalDelete: $path deleted on server and removed from index")
            } else {
                // 403 — note belongs to a different user's workspace (stale index entry).
                // 404 — already deleted on server.
                // Either way: not ours to delete — cleaned up locally.
                kernel.logW("handleLocalDelete: $path — server returned 403/404, cleaned up locally (stale entry)")
            }
        } catch (e: SyncApiException) {
            kernel.logE("handleLocalDelete: failed to delete $path on server", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            kernel.logE("handleLocalDelete: failed to delete $path on server", e)
        } finally {
            api.close()
        }
    }

    // ── Binary workspace file sync ────────────────────────────────────────────

    private suspend fun syncWorkspaceFiles(workspaceId: String, pullOnly: Boolean) {
        val token = loadToken()
        if (token == null) { kernel.logW("syncWorkspaceFiles: no token, aborting"); return }

        val vaultCreds = stateStore.loadVaultCredentials()
        if (vaultCreds == null) { kernel.logW("syncWorkspaceFiles: no vault creds, aborting"); return }

        val serverUrl = kernel.getServerUrl()
        val api = SyncApiClient(baseUrl = serverUrl, token = token)
        try {
            workspaceSyncManager.syncWorkspaceFiles(workspaceId, api, vaultCreds, pullOnly = pullOnly)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            kernel.logE("syncWorkspaceFiles: failed", e)
        } finally {
            api.close()
        }
    }

    // ── Full note sync (pull then push) ───────────────────────────────────────

    private suspend fun syncNote(path: String, pullOnly: Boolean): Unit = syncMutex.withLock {
        kernel.logD("syncNote(pullOnly=$pullOnly): $path")

        val token = loadToken()
        if (token == null) { kernel.logW("syncNote: no token, aborting"); return }

        val vaultCreds = stateStore.loadVaultCredentials()
        if (vaultCreds == null) { kernel.logW("syncNote: no vault creds, aborting"); return }

        val serverUrl   = kernel.getServerUrl()
        val workspaceId = stateStore.loadWorkspaceId()
        if (workspaceId == null) { kernel.logW("syncNote: no workspaceId, aborting"); return }

        kernel.logD("syncNote: serverUrl=$serverUrl workspaceId=$workspaceId")

        val api = SyncApiClient(baseUrl = serverUrl, token = token)
        try {
            // ── Note registration ──────────────────────────────────────────
            var noteId = noteIndex.noteIdForPath(path)
            if (noteId == null) {
                kernel.logI("syncNote: registering new note $path")
                val reg = api.registerNote(workspaceId, path)
                noteId  = reg.noteId
                noteIndex.put(path, noteId)
                kernel.logI("syncNote: registered as noteId=$noteId")
                // Key upload is deferred to resolveNoteKey below. The server may have recycled
                // the noteId (soft-delete then re-register for the same path), in which case
                // the existing server key and updates should be used as-is rather than
                // overwriting the key with a freshly generated one.
            } else {
                kernel.logD("syncNote: known noteId=$noteId")
            }

            // Wrap in a single-element array so the coroutine state machine holds a stable
            // object reference rather than a mutable ByteArray slot.  Direct `var ByteArray`
            // reassignment across suspension points causes a GC type-mismatch validation
            // error in Kotlin/Wasm ("expression has type (ref null X) but expected (ref null Y)").
            val rawNoteKeyRef = try { 
                arrayOf(resolveNoteKey(noteId, api, vaultCreds)) 
            } catch (e: IllegalStateException) {
                if (e.message?.contains("Vault locked") == true) {
                    kernel.logW("syncNote: vault is locked, aborting sync for $path")
                    return@withLock
                }
                throw e
            } catch (e: Throwable) {
                // If the private key we loaded is wrong (e.g. from an old vault), decryption fails with BadPaddingException
                // or AEADBadTagException (wrapped in an implementation-specific crypto exception).
                // Catch Throwable because WasmJS wraps DOMExceptions (like OperationError) as Throwable.
                kernel.logE("syncNote: failed to decrypt server note key for $noteId (wrong vault password or stale vault)", e)
                throw e
            }
            val isNewDoc = !documents.containsKey(noteId)
            var doc = documents.getOrPut(noteId) { NoteDocument() }
            var docIsWarm = !isNewDoc  // already warm if in-memory from a prior sync
            if (isNewDoc) {
                // Wrap ByteArray in Array<ByteArray> so the coroutine state machine stores
                // a struct-type reference instead of a raw ByteArray (Wasm array type).
                // ByteArray is not a subtype of Any in the Wasm GC type hierarchy, so any
                // ByteArray local that spans a suspension point causes a validation error.
                val savedStateRef = arrayOf(stateStore.loadDocState(noteId))
                if (savedStateRef[0] != null) {
                    try {
                        doc.applyUpdate(savedStateRef[0]!!)
                        docIsWarm = true
                        kernel.logD("syncNote: restored persisted doc state for $noteId")
                    } catch (e: Exception) {
                        kernel.logW("syncNote: corrupted saved doc state for $noteId, clearing: ${e.message}")
                        stateStore.clearNoteDocState(noteId)
                        val freshDoc = NoteDocument()
                        documents[noteId] = freshDoc
                        doc = freshDoc
                        // docIsWarm stays false
                    }
                }
            }

            // ── Cold-start bootstrap ───────────────────────────────────────
            var lastSeq = stateStore.loadLastSeq(noteId)
            kernel.logD("syncNote: lastSeq=$lastSeq")

            if (lastSeq == 0L) {
                kernel.logD("syncNote: attempting snapshot bootstrap for $noteId")
                val bootstrappedSeq = snapshots.bootstrapFromSnapshot(noteId, path, rawNoteKeyRef[0], api, doc)
                if (bootstrappedSeq != null) {
                    lastSeq = bootstrappedSeq
                    docIsWarm = true
                    kernel.logI("syncNote: bootstrapped from snapshot seqUpTo=$bootstrappedSeq")
                } else {
                    kernel.logD("syncNote: no snapshot, pulling from seq 0")
                }
            }

            // ── Load local content before pull ────────────────────────────
            // Capture any offline edits into the CRDT before remote updates
            // are applied. This enables a true 3-way merge:
            //   base state (restored doc) + local edits + remote edits
            // Without this, the pull phase would overwrite the local file
            // before loadFromContent ever runs, silently discarding local work.
            //
            // Guard: only run on warm docs. A fresh doc (no saved state, no
            // snapshot) must receive server ops first to get authoritative
            // character IDs. Loading local content into a fresh doc creates
            // parallel char IDs → Yrs interleaves them (FußobnneDDMn bug).
            var prePullFailed = false
            if (docIsWarm) {
                val localContentBeforePull = readContent(path)
                if (localContentBeforePull != null) {
                    try {
                        doc.loadFromContent(TwoNoteParser.parse(localContentBeforePull))
                    } catch (e: Exception) {
                        // The saved CRDT state is inconsistent with the local file.
                        // Drop the CRDT and continue: the pull will rebuild it from
                        // server history (server content wins this cycle).
                        // Local edits made since the last push are lost for this cycle;
                        // the user can re-edit and the next push will capture them.
                        kernel.logW("syncNote: loadFromContent failed pre-pull for $path, dropping CRDT and continuing with pull: ${e.message}")
                        stateStore.clearNoteDocState(noteId)
                        val freshDoc = NoteDocument()
                        documents[noteId] = freshDoc
                        doc = freshDoc
                        prePullFailed = true
                    }
                }
            }

            // ── Pull ───────────────────────────────────────────────────────
            // Wrap ByteArray? in array for same Wasm GC reason as savedStateRef/rawNoteKeyRef.
            // lastSvRef[0] is used in the push phase (lines below); it spans many suspension
            // points and must not be stored as a raw ByteArray in the continuation.
            val lastSvRef = arrayOf(stateStore.loadStateVector(noteId))
            val updates = api.pullUpdates(noteId, afterSeq = lastSeq)
            kernel.logD("syncNote: pulled ${updates.size} update(s) for $noteId")

            var rekeyedThisCycle = false
            for (update in updates) {
                val ciphertext = decodeBase64(update.ciphertext)
                // Kotlin/Wasm compiler bug: using `val x = try { ByteArray } catch { Unit-suspensions }`
                // causes the coroutine state machine to store kotlin.Unit into a ByteArray-typed
                // TRY_RESULT field (state machine field $TRY_RESULT31). Wasm GC validation rejects this
                // because Unit (type index 1155) is not ByteArray (type index 1231).
                // Fix: make this a try-STATEMENT (not a try-expression) so no ByteArray-typed
                // TRY_RESULT field is generated. The catch always breaks or throws, so plaintextRef[0]
                // is always non-null when we reach doc.applyUpdate below.
                val plaintextRef = arrayOf<ByteArray?>(null)
                try {
                    plaintextRef[0] = SyncCrypto.decryptNote(rawNoteKeyRef[0], ciphertext)
                } catch (e: Throwable) {
                    // Decryption failed — wrong key.
                    kernel.logW("syncNote: decryptNote failed for $noteId seq=${update.seq}: ${e.message}")
                    stateStore.saveNoteKey(noteId, "")
                    val failCount = (decryptionFailureCount[noteId] ?: 0) + 1
                    decryptionFailureCount[noteId] = failCount
                    if (failCount >= 2) {
                        // Re-fetching the server key still produces the wrong key — the
                        // server's stored key is corrupt (e.g. this device uploaded a random
                        // key during a race condition in a previous session, and the server
                        // recycles noteIds on delete so deleting+re-registering doesn't help).
                        //
                        // Recovery: generate a fresh key, upload it, advance lastSeq past
                        // all updates we can no longer decrypt (so we never re-pull them),
                        // reset the in-memory CRDT, and let the push phase re-push the local
                        // file contents with the new key.
                        kernel.logW("syncNote: $failCount consecutive decryption failures for $noteId — re-keying note")
                        decryptionFailureCount.remove(noteId)
                        prePullFailed = false  // prevent spurious deleteNote in push-phase catch
                        try {
                            val freshKeyRef    = arrayOf(SyncCrypto.generateNoteKey())
                            // Pre-encode to String (struct type, safe in coroutine continuation)
                            // and wrap freshKey in arrayOf() so no raw ByteArray spans a suspension.
                            val encFreshKeyB64 = encodeBase64(SyncCrypto.encryptNoteKey(freshKeyRef[0], decodeBase64(vaultCreds.publicKey)))
                            val freshKeyB64    = encodeBase64(freshKeyRef[0])
                            api.uploadNoteKey(noteId, encFreshKeyB64)
                            stateStore.saveNoteKey(noteId, freshKeyB64)
                            rawNoteKeyRef[0] = freshKeyRef[0]
                            // Reset the CRDT first (clears doc, sv, AND seq), then advance
                            // lastSeq past every update we pulled but couldn't decrypt so
                            // future cycles never re-pull this dead history. Order matters:
                            // clearNoteDocState wipes sync_seq_*, so saveLastSeq must come after.
                            stateStore.clearNoteDocState(noteId)
                            val maxSeq = updates.maxOf { it.seq }
                            lastSeq = maxSeq
                            stateStore.saveLastSeq(noteId, maxSeq)
                            doc = NoteDocument()
                            documents[noteId] = doc
                            rekeyedThisCycle = true
                            kernel.logI("syncNote: re-keyed $noteId; advanced to seq=$maxSeq, local content will be pushed with new key")
                        } catch (rekeyEx: Exception) {
                            kernel.logW("syncNote: re-key failed for $noteId: ${rekeyEx.message}")
                            throw e  // give up this cycle; retry next time
                        }
                        break  // skip remaining undecrytable updates
                    } else {
                        throw e  // first failure: abort, next cycle re-fetches key from server
                    }
                }
                // catch always breaks (re-key) or throws — only reach here when try succeeded
                doc.applyUpdate(plaintextRef[0]!!)
                if (update.seq > lastSeq) {
                    lastSeq = update.seq
                    stateStore.saveLastSeq(noteId, update.seq)
                }
            }

            // All updates decrypted successfully — reset the failure counter.
            if (!rekeyedThisCycle) decryptionFailureCount.remove(noteId)

            if (updates.isNotEmpty() && !rekeyedThisCycle) {
                val merged     = doc.toNoteContent()
                val serialized = TwoNoteSerializer.serialize(merged)
                DefaultFileSystem.writeAsync(HostEnv.defaultWorkspaceDir / path, serialized.encodeToByteArray())
                kernel.logI("syncNote: merged ${updates.size} update(s) into $path")
                kernel.publishEvent("file_changed", FileEvent("write", path, source = "org.twonote.sync"))
            }

            // ── Push ───────────────────────────────────────────────────────
            if (pullOnly) {
                kernel.logD("syncNote: pull-only mode, skipping push for $path")
                // Only persist doc state when the CRDT actually has content.
                // If the CRDT is cold (no savedState, no pulled updates), saving an
                // empty op log would mark the doc as "warm" on the next cycle — causing
                // pre-pull loadFromContent to diff "" against the full file, insert the
                // entire body under a fresh clientId, and produce doubled content when
                // merged with the original server ops.
                // Also skip for re-keyed notes — they have an empty doc; the next
                // non-pull-only cycle will push and persist proper state.
                if ((docIsWarm || updates.isNotEmpty()) && !rekeyedThisCycle) {
                    // When pre-pull loadFromContent failed, the current doc was rebuilt by
                    // applying server updates to a fresh recovery doc. That state may carry
                    // the same corrupt Yrs internal structure that caused the panic.
                    // Apply the same cleanup as the push path: reset to a fresh doc, load
                    // from the (now server-merged) file, and persist that clean state so the
                    // next cycle restores a CRDT that matches the file exactly — no diff, no panic.
                    if (prePullFailed) {
                        val rawContentForClean = readContent(path)
                        if (rawContentForClean != null) {
                            val cleanDoc = NoteDocument()
                            documents[noteId] = cleanDoc
                            doc = cleanDoc
                            try {
                                cleanDoc.loadFromContent(TwoNoteParser.parse(rawContentForClean))
                                stateStore.saveDocState(noteId, cleanDoc.encodeUpdate(null))
                                kernel.logD("syncNote: pull-only prePullFailed — saved clean doc state for $noteId")
                            } catch (e: Exception) {
                                kernel.logW("syncNote: pull-only prePullFailed — clean loadFromContent also failed for $path, clearing state: ${e.message}")
                                stateStore.clearNoteDocState(noteId)
                                documents.remove(noteId)
                            }
                        } else {
                            stateStore.clearNoteDocState(noteId)
                            documents.remove(noteId)
                        }
                    } else {
                        stateStore.saveDocState(noteId, doc.encodeUpdate(null))
                    }
                }
                return
            }
            val rawContent = readContent(path)
            if (rawContent == null) {
                // File is gone — either deleted by the user or never written locally.
                // Pull phase already handles writing if the server has content.
                // Never recreate a stub here: that causes files deleted externally to reappear.
                kernel.logI("syncNote: $path not found locally, skipping push")
                return
            }

            val parsed = TwoNoteParser.parse(rawContent)
            // When the pre-pull loadFromContent panicked, the CRDT was rebuilt by applying
            // all corrupt server updates sequentially. Saving that CRDT as docState would
            // restore the same corrupt internal state next cycle → Yrs panic every time.
            // Reset to a fresh doc HERE so that:
            //   1. loadFromContent below builds a clean CRDT from local content only
            //   2. The docState saved after push is clean (no corrupt server ops)
            //   3. Next cycle: restore clean CRDT → pre-pull loadFromContent succeeds → no panic
            if (prePullFailed) {
                doc = NoteDocument()
                documents[noteId] = doc
                kernel.logD("syncNote: reset doc to fresh for push phase (prePullFailed) for $noteId")
            }
            val svBeforeLoad = doc.encodeStateVector()
            try {
                doc.loadFromContent(parsed)
            } catch (e: Exception) {
                // CRDT is corrupted — clear persisted state so next cycle cold-starts
                // from server and rebuilds a clean op log.
                kernel.logW("syncNote: loadFromContent failed push-phase for $path, resetting CRDT state: ${e.message}")
                stateStore.clearNoteDocState(noteId)
                documents.remove(noteId)
                // If pre-pull also failed, the server history itself is corrupted:
                // every cold-start rebuilds the same broken CRDT → same crash loop.
                // Wipe the server note so the next sync re-registers and re-pushes
                // clean content from the local file.
                if (prePullFailed) {
                    kernel.logW("syncNote: both pre-pull and push-phase failed for $path — wiping server note $noteId to break corruption loop")
                    try {
                        api.deleteNote(noteId)
                        noteIndex.removeByPath(path)
                        kernel.logI("syncNote: server note $noteId deleted; next sync will re-push clean content")
                    } catch (deleteEx: Exception) {
                        kernel.logW("syncNote: failed to delete corrupted server note $noteId: ${deleteEx.message}")
                    }
                }
                throw e
            }
            val svAfterLoad = doc.encodeStateVector()
            stateStore.saveDocState(noteId, doc.encodeUpdate(null))

            // Yrs encodes an "empty update" as 2 bytes [0,0] even when nothing changed.
            // Guard against no-op pushes by comparing state vectors: if nothing was
            // inserted by loadFromContent and no remote updates were pulled, skip push.
            val hasNewContent = lastSvRef[0] == null || !svAfterLoad.contentEquals(lastSvRef[0])
            if (!hasNewContent) {
                kernel.logD("syncNote: no local changes since last push for $noteId, skipping")
                return
            }

            val delta = doc.encodeUpdate(lastSvRef[0])
            kernel.logD("syncNote: delta size=${delta.size} bytes for $noteId")

            // Skip the degenerate 2-byte empty-update case (belt-and-suspenders).
            if (delta.size > 2) {
                val encrypted = SyncCrypto.encryptNote(rawNoteKeyRef[0], delta)
                val pushResp  = api.pushUpdate(noteId, deviceId, encrypted)
                val newSeq    = pushResp.seq
                kernel.logI("syncNote: pushed delta (${delta.size}B) → seq=$newSeq for $noteId")

                stateStore.saveStateVector(noteId, doc.encodeStateVector())
                stateStore.saveLastSeq(noteId, newSeq)

                // Compact to S3 snapshot if enough deltas have accumulated.
                // Pass the full Yrs op log so the new snapshot carries char IDs,
                // allowing any device to cold-start without a full history pull.
                snapshots.maybeCompact(noteId, path, rawNoteKeyRef[0], api, newSeq, doc.encodeUpdate(null))
            } else {
                kernel.logD("syncNote: delta is empty update, skipping push for $noteId")
            }
        } catch (e: SyncApiException) {
            if (e.statusCode == 403) {
                kernel.logW("syncNote: 403 for $path — workspace access denied")
                throw WorkspaceAccessException()
            }
            throw e
        } catch (e: Throwable) {
            // WasmJS: typed catch for SyncApiException is unreliable in coroutines —
            // the typed clause may fall through here. Re-check status code via cast.
            // Also catches non-Exception Throwables (OPFS/WebCrypto DOM errors on Wasm).
            if (e is CancellationException) throw e
            val apiEx = e as? SyncApiException
            if (apiEx?.statusCode == 403) {
                kernel.logW("syncNote: 403 for $path — workspace access denied")
                throw WorkspaceAccessException()
            }
            throw e
        } finally {
            api.close()
        }
    }

    // ── Migrations ─────────────────────────────────────────────────────────────

    /**
     * Migration v1 — clear corrupted per-note CRDT states.
     *
     * Bugs fixed before this migration could produce corrupted Yrs op logs:
     *  - pre-pull loadFromContent on a fresh YDoc (no saved state) caused parallel
     *    char-ID trees → character interleaving on merge.
     *  - pullOnly path skipped saveDocState → on restart, stale CRDT was diffed
     *    against the already-merged file → remote ops re-inserted under local IDs.
     *
     * Clearing sync_doc_*, sync_sv_*, sync_seq_* for every known note forces a
     * full re-pull from the server (snapshot bootstrap + delta) on the next cycle.
     * The server's authoritative content is written to disk, replacing any corrupted
     * local file.  The docIsWarm guard prevents pre-pull loadFromContent from running
     * on the fresh CRDT, so the clean state is preserved.
     */
    private suspend fun runMigrations() {
        val CURRENT_MIGRATION_VERSION = 1
        val stored = stateStore.loadMigrationVersion()
        if (stored >= CURRENT_MIGRATION_VERSION) return

        kernel.logI("runMigrations: running migration v1 — clearing corrupted note CRDT states")
        for (path in noteIndex.allPaths()) {
            val noteId = noteIndex.noteIdForPath(path) ?: continue
            stateStore.clearNoteDocState(noteId)
            documents.remove(noteId)
            kernel.logD("runMigrations: cleared doc state for $path ($noteId)")
        }
        stateStore.saveMigrationVersion(CURRENT_MIGRATION_VERSION)
        kernel.logI("runMigrations: migration v1 complete")
    }

    private suspend fun ensureWorkspace() {
        // Fast path: workspace already confirmed this session.
        // Guard: clearVaultState() or resetWorkspaceState() may have wiped the stored ID while
        // workspaceConfirmed was already true.  If storage is empty the flag is stale — fall
        // through to re-confirm so we don't loop forever in runSyncAll.
        if (workspaceConfirmed) {
            if (stateStore.loadWorkspaceId() != null) {
                kernel.logD("ensureWorkspace: already confirmed, skipping")
                return
            }
            kernel.logW("ensureWorkspace: workspaceConfirmed=true but stored workspaceId is gone — re-confirming")
            workspaceConfirmed = false
        }
        val token = loadToken()
        if (token == null) { kernel.logW("ensureWorkspace: no token, cannot create workspace"); return }

        val serverUrl = kernel.getServerUrl()
        val api = SyncApiClient(baseUrl = serverUrl, token = token)
        try {
            val serverWorkspaces = api.listWorkspaces()

            val stored = stateStore.loadWorkspaceId()
            if (stored != null) {
                // Validate the stored workspaceId is still valid on this account.
                if (serverWorkspaces.any { it.id == stored }) {
                    // If there are multiple workspaces and the NoteIndex is empty,
                    // the stored workspace may be an empty orphan created on a
                    // previous install while notes live in a sibling workspace.
                    // Switch to the first sibling that actually has notes.
                    if (serverWorkspaces.size > 1 && noteIndex.allPaths().isEmpty()) {
                        val richer = serverWorkspaces
                            .filter { it.id != stored }
                            .firstOrNull { ws ->
                                try { api.listNotes(ws.id).isNotEmpty() } catch (_: Exception) { false }
                            }
                        if (richer != null) {
                            kernel.logI("ensureWorkspace: workspace $stored is empty, switching to richer workspace ${richer.id}")
                            stateStore.saveWorkspaceId(richer.id)
                            workspaceConfirmed = true
                            return
                        }
                    }
                    kernel.logD("ensureWorkspace: already have workspaceId=$stored")
                    workspaceConfirmed = true
                    return
                }
                kernel.logW("ensureWorkspace: stored workspaceId=$stored not found in server list — re-adopting")
                stateStore.saveWorkspaceId(null)
            }

            // On a new device, adopt the workspace with the most notes (or the first
            // if none have notes yet) so all devices share one workspace.
            if (serverWorkspaces.isNotEmpty()) {
                val ws = serverWorkspaces
                    .maxByOrNull { ws -> try { api.listNotes(ws.id).size } catch (_: Exception) { 0 } }
                    ?: serverWorkspaces.first()
                stateStore.saveWorkspaceId(ws.id)
                kernel.logI("ensureWorkspace: adopted existing workspace id=${ws.id} name='${ws.name}'")
                workspaceConfirmed = true
                return
            }

            kernel.logI("ensureWorkspace: creating workspace on server")
            val ws = api.createWorkspace("My Workspace")
            stateStore.saveWorkspaceId(ws.id)
            kernel.logI("ensureWorkspace: workspace created id=${ws.id}")
            workspaceConfirmed = true
            kernel.publishEvent("org.twonote.sync.workspace_created", mapOf("workspaceId" to ws.id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            kernel.logE("ensureWorkspace: failed", e)
        } finally {
            api.close()
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private suspend fun resolveNoteKey(
        noteId: String,
        api: SyncApiClient,
        vaultCreds: StateStore.VaultCredentials,
    ): ByteArray {
        val cached = stateStore.loadNoteKey(noteId)
        if (cached != null) {
            kernel.logD("resolveNoteKey: using cached key for $noteId")
            return decodeBase64(cached)
        }
        kernel.logD("resolveNoteKey: fetching key from server for $noteId")
        // getNoteKey returns null on 404 — avoids typed SyncApiException catch which is
        // unreliable in Kotlin/WasmJS coroutines (typed catch falls through to Exception).
        val keyResp = api.getNoteKey(noteId)
        return if (keyResp == null) {
            // Key not on server. Safe to generate only if no updates exist yet
            // (e.g. note was registered but key upload failed before any push).
            // If updates already exist, they were encrypted with a different key
            // (race condition with another device, or a cross-device note whose
            // key upload hasn't completed yet). Generating a new key here would
            // overwrite the correct server key and permanently break decryption
            // on all devices. Skip this cycle — the next will retry.
            val existingUpdates = api.pullUpdates(noteId, afterSeq = 0L)
            if (existingUpdates.isNotEmpty()) {
                kernel.logW("resolveNoteKey: no key on server for $noteId but ${existingUpdates.size} update(s) exist — deferring")
                throw NoteKeyUnavailableException(noteId, existingUpdates.size)
            }
            kernel.logW("resolveNoteKey: key missing on server for $noteId — generating and uploading")
            val rawKey    = SyncCrypto.generateNoteKey()
            val pubKeyDer = decodeBase64(vaultCreds.publicKey)
            val encKey    = SyncCrypto.encryptNoteKey(rawKey, pubKeyDer)
            api.uploadNoteKey(noteId, encodeBase64(encKey))
            stateStore.saveNoteKey(noteId, encodeBase64(rawKey))
            kernel.logI("resolveNoteKey: uploaded missing key for $noteId")
            rawKey
        } else {
            val encKey     = decodeBase64(keyResp.encryptedKey)
            val privKeyDer = loadPrivateKey(vaultCreds)
            val rawKey     = SyncCrypto.decryptNoteKey(encKey, privKeyDer)
            stateStore.saveNoteKey(noteId, encodeBase64(rawKey))
            rawKey
        }
    }

    private suspend fun loadPrivateKey(vaultCreds: StateStore.VaultCredentials): ByteArray {
        val sessionKey = stateStore.loadSessionPrivateKey()
            ?: error("Vault locked — call unlockVault() first")
        return decodeBase64(sessionKey)
    }

    /**
     * Returns a valid access token, refreshing it first if it is within 60 seconds of
     * expiry. Returns null (and publishes [AUTH_EXPIRED_EVENT]) if no token is stored or
     * if the refresh token itself is expired/revoked.
     */
    private suspend fun loadToken(): String? {
        val raw = kernel.getSecret<String>("token_response").getOrNull() ?: return null
        val tokenResponse = try {
            tokenJson.decodeFromString(TokenResponse.serializer(), raw)
        } catch (_: Exception) { return null }

        val accessToken = tokenResponse.idToken ?: tokenResponse.accessToken ?: return null
        if (!accessToken.contains(".")) {
            kernel.logW("loadToken: stored token is opaque (not a JWT) — forcing re-login")
            kernel.publishEvent(AUTH_EXPIRED_EVENT, emptyMap<String, String>())
            return null
        }

        // If we have an expiry timestamp and the token is still fresh, use it as-is.
        val expiresAt = tokenResponse.expiresAt
        val nowMs = kotlin.time.Clock.System.now().toEpochMilliseconds()
        if (expiresAt == null || nowMs < expiresAt - REFRESH_BUFFER_MS) {
            return accessToken
        }

        // Token is expired (or within the buffer window) — attempt silent refresh.
        val refreshToken = tokenResponse.refreshToken
        if (refreshToken == null) {
            kernel.logW("loadToken: token expired and no refresh_token stored — forcing re-login")
            kernel.publishEvent(AUTH_EXPIRED_EVENT, emptyMap<String, String>())
            return null
        }

        return try {
            kernel.logI("loadToken: access token expiring, refreshing via refresh_token")
            val newToken = authManager.refreshAccessToken(refreshToken)
            val tokenToParse = newToken.idToken ?: newToken.accessToken ?: ""
            val claims = parseJwtClaims(tokenToParse)
            val newExpiresAt = if (claims?.exp != null) {
                claims.exp * 1000L
            } else {
                nowMs + (newToken.expiresIn ?: 3600) * 1000L
            }
            // Stamp expiresAt on the new token and persist it.
            val withExpiry = newToken.copy(
                // Preserve the old refresh_token if the provider didn't issue a new one (no rotation).
                refreshToken = newToken.refreshToken ?: tokenResponse.refreshToken,
                expiresAt    = newExpiresAt,
            )
            val encoded = tokenJson.encodeToString(TokenResponse.serializer(), withExpiry)
            kernel.setSecret("token_response", encoded)
            kernel.logI("loadToken: token refreshed successfully, new expiry in ${(newExpiresAt - nowMs) / 1000}s")
            withExpiry.idToken ?: withExpiry.accessToken
        } catch (e: Exception) {
            // Check if the token was already refreshed by another coroutine while we were waiting on the mutex lock
            val currentRaw = kernel.getSecret<String>("token_response").getOrNull()
            if (currentRaw != null && currentRaw != raw) {
                val currentResp = try { tokenJson.decodeFromString(TokenResponse.serializer(), currentRaw) } catch (_: Exception) { null }
                val currentExp = currentResp?.expiresAt
                if (currentExp != null && nowMs < currentExp - REFRESH_BUFFER_MS) {
                    kernel.logI("loadToken: token was already refreshed by another coroutine, using new token")
                    return currentResp.idToken ?: currentResp.accessToken
                }
            }

            kernel.logE("loadToken: token refresh failed — forcing re-login", e)
            kernel.publishEvent(AUTH_EXPIRED_EVENT, emptyMap<String, String>())
            null
        }
    }

    companion object {
        /** How many milliseconds before [TokenResponse.expiresAt] we proactively refresh. */
        private const val REFRESH_BUFFER_MS = TOKEN_REFRESH_BUFFER_MS
        /** Event published when the refresh token is expired/missing; LoginViewModel listens. */
        const val AUTH_EXPIRED_EVENT = "org.twonote.sync.auth_expired"
    }

    /**
     * Signals that the server returned 403 on a workspace or note operation, meaning the
     * stored workspace/note IDs belong to a different user than the current token.
     * Caught by [runSyncAll] to trigger [resetWorkspaceState].
     */
    private class WorkspaceAccessException : Exception(
        "Server returned 403 — stored workspace state belongs to a different user"
    )

    /**
     * Thrown by [resolveNoteKey] when the server has no key for a note that already has
     * encrypted updates. Generating a new key in this case would overwrite the correct key
     * and permanently break decryption on all devices. The sync cycle is skipped; the next
     * cycle will retry once the key becomes available (e.g. after the registering device
     * uploads it, or after a race condition resolves).
     */
    private class NoteKeyUnavailableException(noteId: String, updateCount: Int) : Exception(
        "No key on server for $noteId but $updateCount update(s) exist — deferring until key is available"
    )

    /**
     * Clears all stale workspace state so the next [runSyncAll] cycle re-discovers
     * the workspace and note index for the current authenticated user.
     */
    private suspend fun resetWorkspaceState() {
        workspaceConfirmed = false
        stateStore.saveWorkspaceId(null)
        noteIndex.clear()
        documents.clear()
        kernel.logW("SyncEngine: workspace state reset — next sync will re-discover workspace for current user")
    }

    /**
     * Returns the current content for [path], preferring the editor's live in-memory
     * state over the on-disk file.
     *
     * The editor may have unsaved edits (auto-save debounce is 2 s).  Reading from
     * the editor directly ensures those edits are included in CRDT diffs and server
     * pushes, preventing concurrent-insert interleaving caused by partial pushes.
     *
     * Falls back to a direct disk read if the editor plugin is not loaded or the
     * file is not currently open.
     */
    private suspend fun readContent(path: String): String? {
        val fromEditor = try {
            kernel.sendRequest<String>(
                targetNamespace = "org.twonote.editor",
                action         = "editor.getContent",
                payload        = path,
            ).getOrNull()
        } catch (_: Exception) { null }
        if (fromEditor != null) return fromEditor
        return try {
            DefaultFileSystem.readAsync(HostEnv.defaultWorkspaceDir / path).decodeToString()
        } catch (_: Exception) { null }
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun decodeBase64(s: String): ByteArray = kotlin.io.encoding.Base64.decode(s)

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun encodeBase64(b: ByteArray): String = kotlin.io.encoding.Base64.encode(b)
}

/** Returns true for any file that should be synced as a CRDT note (not a binary blob). */
internal fun isNoteFile(name: String): Boolean =
    name.endsWith(".md")
