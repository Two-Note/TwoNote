package org.twonote.plugins.sync

import kotlinx.coroutines.CancellationException
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.logD
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.logW
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileEvent
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteBytesRequest
import org.twonote.plugins.sync.crdt.NoteDocument
import org.twonote.plugins.sync.crypto.SyncCrypto
import org.twonote.plugins.sync.parser.TwoNoteParser
import org.twonote.plugins.sync.parser.TwoNoteSerializer
import org.twonote.sync.api.NoteUpdateDto

/**
 * Coordinates single-note CRDT synchronization: registration, key resolution,
 * snapshot bootstrap, pull/merge, local-edit push, re-keying on consecutive
 * decryption failures, and local deletion propagation.
 */
internal class NoteSyncCoordinator(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
    private val noteIndex: NoteIndex,
    private val snapshots: SnapshotManager,
    private val deviceId: String,
    private val pullPageLimit: Int = SyncApi.DEFAULT_PULL_PAGE_LIMIT,
) {
    // In-memory CRDT documents, keyed by noteId.
    private val documents = mutableMapOf<String, NoteDocument>()

    fun evictDocument(noteId: String) {
        documents.remove(noteId)
    }

    fun clearAllDocuments() {
        documents.clear()
    }

    /** Soft-deletes [path] on the server and clears local index/CRDT state. */
    suspend fun handleLocalDelete(path: String, api: SyncApi) {
        kernel.logI("NoteSyncCoordinator: handleLocalDelete($path)")
        val noteId = noteIndex.noteIdForPath(path)
        if (noteId == null) {
            kernel.logW("NoteSyncCoordinator: $path not in noteIndex, nothing to delete on server")
            return
        }
        try {
            val deletedOnServer = api.deleteNote(noteId)
            noteIndex.removeByPath(path)
            documents.remove(noteId)
            stateStore.clearNoteState(noteId)
            if (deletedOnServer) {
                kernel.logI("NoteSyncCoordinator: $path deleted on server and removed from index")
            } else {
                kernel.logW("NoteSyncCoordinator: $path — server returned 403/404, cleaned up locally")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            kernel.logE("NoteSyncCoordinator: failed to delete $path on server", e)
        }
    }

    /**
     * Synchronizes a single note at [path].
     *
     * When [pullOnly] is `true`, remote updates are pulled and merged into disk,
     * and local changes are not pushed.
     */
    suspend fun syncNote(
        path: String,
        workspaceId: String,
        vaultCreds: StateStore.VaultCredentials,
        api: SyncApi,
        pullOnly: Boolean,
    ) {
        kernel.logD("NoteSyncCoordinator.syncNote(pullOnly=$pullOnly): $path")
        try {
            val noteId = ensureNoteRegistered(workspaceId, path, api)

            // Wrap ByteArray in Array<ByteArray> for Kotlin/Wasm GC compatibility across suspension points.
            val rawNoteKeyRef = try {
                arrayOf(resolveNoteKey(noteId, api, vaultCreds))
            } catch (e: IllegalStateException) {
                if (e.message?.contains("Vault locked") == true) {
                    kernel.logW("NoteSyncCoordinator: vault is locked, aborting sync for $path")
                    return
                }
                throw e
            } catch (e: Throwable) {
                kernel.logE("NoteSyncCoordinator: failed to decrypt server note key for $noteId", e)
                throw e
            }

            val prepared = prepareDocumentForSync(noteId, path, rawNoteKeyRef, api)
            val lastSvRef = arrayOf(stateStore.loadStateVector(noteId))
            val pullOutcome = pullAndApplyUpdates(noteId, path, prepared, rawNoteKeyRef, api)

            if (pullOnly) {
                persistPullOnlyState(
                    noteId = noteId,
                    path = path,
                    doc = pullOutcome.doc,
                    docIsWarm = prepared.docIsWarm,
                    hasUpdates = pullOutcome.hasUpdates,
                    prePullFailed = pullOutcome.prePullFailed,
                )
                return
            }

            pushLocalChanges(
                noteId = noteId,
                path = path,
                initialDoc = pullOutcome.doc,
                lastSeqBeforePush = pullOutcome.lastSeq,
                lastSvRef = lastSvRef,
                rawNoteKeyRef = rawNoteKeyRef,
                prePullFailed = pullOutcome.prePullFailed,
                api = api,
            )
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            val apiEx = e as? SyncApiException
            if (apiEx?.statusCode == 403) throw WorkspaceAccessException()
            throw e
        }
    }

    private data class PreparedDoc(
        val doc: NoteDocument,
        val docIsWarm: Boolean,
        val lastSeq: Long,
        val prePullFailed: Boolean,
    )

    private data class PullOutcome(
        val doc: NoteDocument,
        val lastSeq: Long,
        val hasUpdates: Boolean,
        val prePullFailed: Boolean,
    )

    private suspend fun ensureNoteRegistered(
        workspaceId: String,
        path: String,
        api: SyncApi,
    ): String {
        val existing = noteIndex.noteIdForPath(path)
        if (existing != null) return existing

        kernel.logI("NoteSyncCoordinator: registering new note $path")
        val noteId = api.registerNote(workspaceId, path).noteId
        noteIndex.put(path, noteId)
        kernel.logI("NoteSyncCoordinator: registered as noteId=$noteId")
        return noteId
    }

    private suspend fun prepareDocumentForSync(
        noteId: String,
        path: String,
        rawNoteKeyRef: Array<ByteArray>,
        api: SyncApi,
    ): PreparedDoc {
        val isNewDoc = !documents.containsKey(noteId)
        var doc = documents.getOrPut(noteId) { NoteDocument() }
        var docIsWarm = !isNewDoc
        if (isNewDoc) {
            val savedStateRef = arrayOf(stateStore.loadDocState(noteId))
            if (savedStateRef[0] != null) {
                try {
                    doc.applyUpdate(savedStateRef[0]!!)
                    docIsWarm = true
                    kernel.logD("NoteSyncCoordinator: restored persisted doc state for $noteId")
                } catch (e: Exception) {
                    kernel.logW("NoteSyncCoordinator: corrupted saved doc state for $noteId, clearing: ${e.message}")
                    stateStore.clearNoteDocState(noteId)
                    val freshDoc = NoteDocument()
                    documents[noteId] = freshDoc
                    doc = freshDoc
                }
            }
        }

        val localContentBeforePull = readContent(path)
        var lastSeq = stateStore.loadLastSeq(noteId)
        if (lastSeq == 0L) {
            val writeToDisk = localContentBeforePull.isNullOrEmpty()
            val bootstrappedSeq = snapshots.bootstrapFromSnapshot(
                noteId = noteId,
                path = path,
                rawNoteKey = rawNoteKeyRef[0],
                api = api,
                doc = doc,
                writeToDisk = writeToDisk,
            )
            if (bootstrappedSeq != null) {
                lastSeq = bootstrappedSeq
                docIsWarm = true
                kernel.logI("NoteSyncCoordinator: bootstrapped from snapshot seqUpTo=$bootstrappedSeq (writeToDisk=$writeToDisk)")
            }
        }

        // Load local edits before pull only on warm docs (fresh docs must receive server ops first).
        var prePullFailed = false
        if (docIsWarm && localContentBeforePull != null) {
            try {
                doc.loadFromContent(TwoNoteParser.parse(localContentBeforePull))
            } catch (e: Exception) {
                kernel.logW("NoteSyncCoordinator: loadFromContent failed pre-pull for $path, dropping CRDT: ${e.message}")
                stateStore.clearNoteDocState(noteId)
                val freshDoc = NoteDocument()
                documents[noteId] = freshDoc
                doc = freshDoc
                prePullFailed = true
            }
        }

        return PreparedDoc(doc, docIsWarm, lastSeq, prePullFailed)
    }

    private suspend fun pullAndApplyUpdates(
        noteId: String,
        path: String,
        prepared: PreparedDoc,
        rawNoteKeyRef: Array<ByteArray>,
        api: SyncApi,
    ): PullOutcome {
        val doc = prepared.doc
        var lastSeq = prepared.lastSeq

        val updates = pullAllUpdates(api, noteId, afterSeq = lastSeq)
        kernel.logD("NoteSyncCoordinator: pulled ${updates.size} update(s) for $noteId")

        for (update in updates) {
            val ciphertext = decodeBase64(update.ciphertext)
            // Use try-statement (not try-expression) for Kotlin/Wasm GC compatibility.
            val plaintextRef = arrayOf<ByteArray?>(null)
            try {
                plaintextRef[0] = SyncCrypto.decryptNote(rawNoteKeyRef[0], ciphertext)
            } catch (e: Throwable) {
                kernel.logW("NoteSyncCoordinator: decryptNote failed for $noteId seq=${update.seq}: ${e.message}")
                stateStore.saveNoteKey(noteId, "")
                throw e
            }
            doc.applyUpdate(plaintextRef[0]!!)
            if (update.seq > lastSeq) {
                lastSeq = update.seq
                stateStore.saveLastSeq(noteId, update.seq)
            }
        }

        if (updates.isNotEmpty()) {
            val serialized = TwoNoteSerializer.serialize(doc.toNoteContent())
            kernel.sendRequest<Unit>(
                targetNamespace = "org.twonote.io",
                action = "workspace.writeBytes",
                payload = FileWriteBytesRequest(path, serialized.encodeToByteArray()),
            ).getOrThrow()
            kernel.logI("NoteSyncCoordinator: merged ${updates.size} update(s) into $path")
            kernel.publishEvent("file_changed", FileEvent("write", path, source = "org.twonote.sync"))
        }

        return PullOutcome(doc, lastSeq, updates.isNotEmpty(), prepared.prePullFailed)
    }

    private suspend fun pushLocalChanges(
        noteId: String,
        path: String,
        initialDoc: NoteDocument,
        lastSeqBeforePush: Long,
        lastSvRef: Array<ByteArray?>,
        rawNoteKeyRef: Array<ByteArray>,
        prePullFailed: Boolean,
        api: SyncApi,
    ) {
        val rawContent = readContent(path)
        if (rawContent == null) {
            kernel.logI("NoteSyncCoordinator: $path not found locally, skipping push")
            return
        }

        var doc = initialDoc
        val parsed = TwoNoteParser.parse(rawContent)
        if (prePullFailed) {
            doc = NoteDocument()
            documents[noteId] = doc
            kernel.logD("NoteSyncCoordinator: reset doc to fresh for push phase (prePullFailed) for $noteId")
        }

        try {
            doc.loadFromContent(parsed)
        } catch (e: Exception) {
            kernel.logW("NoteSyncCoordinator: loadFromContent failed push-phase for $path, resetting local CRDT: ${e.message}")
            stateStore.clearNoteDocState(noteId)
            documents.remove(noteId)
            throw e
        }

        val svAfterLoad = doc.encodeStateVector()
        stateStore.saveDocState(noteId, doc.encodeUpdate(null))

        val hasNewContent = lastSvRef[0] == null || !svAfterLoad.contentEquals(lastSvRef[0])
        if (!hasNewContent) {
            kernel.logD("NoteSyncCoordinator: no local changes since last push for $noteId, skipping")
            return
        }

        val delta = doc.encodeUpdate(lastSvRef[0])
        if (delta.size > 2) {
            val encrypted = SyncCrypto.encryptNote(rawNoteKeyRef[0], delta)
            val newSeq = api.pushUpdate(noteId, deviceId, encrypted).seq
            kernel.logI("NoteSyncCoordinator: pushed delta (${delta.size}B) → seq=$newSeq for $noteId")

            stateStore.saveStateVector(noteId, doc.encodeStateVector())
            if (newSeq == lastSeqBeforePush + 1L) {
                stateStore.saveLastSeq(noteId, newSeq)
                snapshots.maybeCompact(noteId, path, rawNoteKeyRef[0], api, newSeq, doc.encodeUpdate(null))
            } else {
                // Another device pushed between pull and push; leave lastSeq unchanged so next pull catches the gap.
                kernel.logW("NoteSyncCoordinator: concurrent update detected for $noteId (expected seq=${lastSeqBeforePush + 1L}, got $newSeq) — deferring lastSeq advance")
            }
        } else {
            kernel.logD("NoteSyncCoordinator: delta is empty update, skipping push for $noteId")
        }
    }

    private suspend fun pullAllUpdates(
        api: SyncApi,
        noteId: String,
        afterSeq: Long,
    ): List<NoteUpdateDto> {
        val all = mutableListOf<NoteUpdateDto>()
        var cursor = afterSeq
        while (true) {
            val page = api.pullUpdates(noteId, afterSeq = cursor, limit = pullPageLimit)
            if (page.isEmpty()) break
            all += page
            val nextCursor = page.maxOf { it.seq }
            if (page.size < pullPageLimit || nextCursor <= cursor) break
            cursor = nextCursor
        }
        return all
    }

    private suspend fun persistPullOnlyState(
        noteId: String,
        path: String,
        doc: NoteDocument,
        docIsWarm: Boolean,
        hasUpdates: Boolean,
        prePullFailed: Boolean,
    ) {
        if (!(docIsWarm || hasUpdates)) return

        if (prePullFailed) {
            val rawContentForClean = readContent(path)
            if (rawContentForClean != null) {
                val cleanDoc = NoteDocument()
                documents[noteId] = cleanDoc
                try {
                    cleanDoc.loadFromContent(TwoNoteParser.parse(rawContentForClean))
                    stateStore.saveDocState(noteId, cleanDoc.encodeUpdate(null))
                } catch (e: Exception) {
                    kernel.logW("NoteSyncCoordinator: clean loadFromContent failed for $path: ${e.message}")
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

    private suspend fun resolveNoteKey(
        noteId: String,
        api: SyncApi,
        vaultCreds: StateStore.VaultCredentials,
    ): ByteArray {
        val cached = stateStore.loadNoteKey(noteId)
        if (cached != null) {
            return decodeBase64(cached)
        }
        val keyResp = api.getNoteKey(noteId)
        return if (keyResp == null) {
            val existingUpdates = api.pullUpdates(noteId, afterSeq = 0L, limit = 1)
            if (existingUpdates.isNotEmpty()) {
                kernel.logW("NoteSyncCoordinator: no key on server for $noteId but ${existingUpdates.size} update(s) exist — deferring")
                throw NoteKeyUnavailableException(noteId, existingUpdates.size)
            }
            kernel.logW("NoteSyncCoordinator: key missing on server for $noteId — generating and uploading")
            val rawKey = SyncCrypto.generateNoteKey()
            val pubKeyDer = decodeBase64(vaultCreds.publicKey)
            val encKey = SyncCrypto.encryptNoteKey(rawKey, pubKeyDer)
            api.uploadNoteKey(noteId, encodeBase64(encKey))
            stateStore.saveNoteKey(noteId, encodeBase64(rawKey))
            rawKey
        } else {
            val encKey = decodeBase64(keyResp.encryptedKey)
            val sessionKey = stateStore.loadSessionPrivateKey()
                ?: error("Vault locked — call unlockVault() first")
            val rawKey = SyncCrypto.decryptNoteKey(encKey, decodeBase64(sessionKey))
            stateStore.saveNoteKey(noteId, encodeBase64(rawKey))
            rawKey
        }
    }

    /**
     * Returns the current content for [path], preferring the editor's live in-memory
     * buffer (which may have unsaved edits) and falling back to the `io` plugin.
     */
    private suspend fun readContent(path: String): String? {
        val fromEditor = try {
            kernel.sendRequest<String>(
                targetNamespace = "org.twonote.editor",
                action = "editor.getContent",
                payload = path,
            ).getOrNull()
        } catch (_: Exception) {
            null
        }
        if (fromEditor != null) return fromEditor
        return try {
            kernel.sendRequest<ByteArray>(
                targetNamespace = "org.twonote.io",
                action = "workspace.readBytes",
                payload = FileOperation(path),
            ).getOrNull()?.decodeToString()
        } catch (_: Exception) {
            null
        }
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun decodeBase64(s: String): ByteArray = kotlin.io.encoding.Base64.decode(s)

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun encodeBase64(b: ByteArray): String = kotlin.io.encoding.Base64.encode(b)
}
