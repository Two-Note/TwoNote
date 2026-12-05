package org.twonote.plugins.sync

import kotlinx.coroutines.CancellationException
import org.twonote.api.HostEnv
import org.twonote.api.extensions.sendRequest
import org.twonote.api.extensions.logD
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.logW
import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.FileEvent
import org.twonote.api.models.FileWriteBytesRequest
import org.twonote.sync.api.WorkspaceFileItem
import org.twonote.plugins.sync.crypto.SyncCrypto

/**
 * Handles sync of binary workspace files (images, PDFs, any non-.twonote files).
 *
 * Scope: workspace directory, including files in subdirectories (recursive sync).
 *
 * ## 3-way sync algorithm
 *
 * State:
 * - **server**      — files registered on the server (`GET /workspaces/{id}/files`)
 * - **local**       — files present in the local workspace directory
 * - **lastSynced**  — Map<path, contentHash> persisted in StateStore after each successful sync
 *
 * Decision table (per path):
 *
 * | server | local | lastSynced | action |
 * |--------|-------|------------|--------|
 * | Y (same hash) | Y | — | nothing |
 * | Y (null hash, pre-V9) | Y (local changed or first) | — | upload (sets server hash) |
 * | Y (null hash, pre-V9) | Y (local unchanged) | local == synced | skip |
 * | Y (server changed) | Y (local unchanged) | local == synced | download |
 * | Y (unchanged) | Y (local changed) | server == synced | upload |
 * | Y (both changed) | Y | both ≠ synced | server wins → download |
 * | Y | missing | never synced | new from server → download |
 * | Y | missing | was synced | deleted locally → delete on server |
 * | missing | Y | never synced | new local file → upload |
 * | missing | Y (unchanged) | was synced | server deleted → delete locally |
 * | missing | Y (changed) | was synced | re-upload (local edit wins over remote delete) |
 */
internal class WorkspaceSyncManager(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
) {

    /**
     * Resolve (or create) the workspace AES key, then run a full 3-way sync of binary files.
     *
     * @param workspaceId  Server workspace UUID string.
     * @param api          Authenticated API client (caller owns close()).
     * @param vaultCreds   Vault credentials for RSA unwrap (mirrors note-key pattern).
     */
    internal suspend fun syncWorkspaceFiles(
        workspaceId: String,
        api: SyncApi,
        vaultCreds: StateStore.VaultCredentials,
        pullOnly: Boolean = false,
    ) {
        kernel.logD("WorkspaceSyncManager: starting for workspaceId=$workspaceId pullOnly=$pullOnly")

        // ── Collect server state ──────────────────────────────────────────────
        val serverFiles: List<WorkspaceFileItem> = try {
            api.listWorkspaceFiles(workspaceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            kernel.logW("WorkspaceSyncManager: failed to list server files — ${e.message}")
            return
        }
        val serverMap: Map<String, WorkspaceFileItem> = serverFiles.associateBy { it.path }

        val rawKey = try {
            resolveWorkspaceKey(workspaceId, api, vaultCreds, hasServerFiles = serverFiles.isNotEmpty())
        } catch (e: IllegalStateException) {
            if (e.message?.contains("Vault locked") == true) {
                kernel.logW("WorkspaceSyncManager: vault is locked, aborting sync")
                return
            }
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            kernel.logE("WorkspaceSyncManager: failed to resolve/decrypt workspace key", e)
            throw e
        }

        // ── Collect local state (paths + hashes) ──────────────────────────────
        // Treat a missing workspace directory as an empty local state so server
        // files are still downloaded on first login (fresh device / fresh OPFS).
        val localEntries = try {
            kernel.sendRequest<List<String>>("org.twonote.io", "workspace.listRecursive", org.twonote.api.models.FileOperation(".")).getOrThrow()
        } catch (e: okio.IOException) {
            kernel.logD("WorkspaceSyncManager: workspace directory not found, treating as empty — ${e.message}")
            emptyList()
        }

        // Map<filename, plaintext bytes> — read once, reuse for hashing and uploading.
        val localBytesMap = mutableMapOf<String, ByteArray>()
        val localHashMap  = mutableMapOf<String, String>()
        for (name in localEntries) {
            if (isNoteFile(name)) continue
            try {
                val bytes = kernel.sendRequest<ByteArray>("org.twonote.io", "workspace.readBytes", org.twonote.api.models.FileOperation(name)).getOrThrow()
                localBytesMap[name] = bytes
                localHashMap[name]  = SyncCrypto.sha256Hex(bytes)
            } catch (e: okio.IOException) {
                kernel.logE("WorkspaceSyncManager: failed to read local file $name", e)
            }
        }

        // ── Load last-synced snapshot ─────────────────────────────────────────
        val lastSynced: Map<String, String> = stateStore.loadWorkspaceSyncedFiles(workspaceId)
        val newSynced = lastSynced.toMutableMap()

        // ── 3-way decision for every known path ───────────────────────────────
        val allPaths = (serverMap.keys + localHashMap.keys + lastSynced.keys).toSet()

        for (path in allPaths) {
            val serverItem  = serverMap[path]
            val serverHash  = serverItem?.contentHash
            val localHash   = localHashMap[path]
            val syncedHash  = lastSynced[path]

            try {
                when {
                    // ── Both sides have the file ──────────────────────────────
                    serverItem != null && localHash != null -> {
                        when {
                            serverHash == localHash -> {
                                // Identical content — nothing to do, just ensure synced.
                                newSynced[path] = localHash
                            }
                            serverHash == null -> {
                                // Pre-V9 server record: no hash stored, cannot detect server-side changes.
                                // Treat server as unchanged:
                                //   - local changed  → upload (sets the hash for future cycles)
                                //   - local unchanged → skip   (avoids infinite re-download loop)
                                if (syncedHash == null || localHash != syncedHash) {
                                    if (pullOnly) {
                                        kernel.logD("WorkspaceSyncManager: $path server hash unknown, local changed, pull-only → skipping upload")
                                    } else {
                                        kernel.logI("WorkspaceSyncManager: $path server hash unknown, local changed (or first sync) → uploading")
                                        val bytes = localBytesMap[path]!!
                                        uploadFile(path, localHash, bytes, workspaceId, rawKey, api)
                                        newSynced[path] = localHash
                                    }
                                } else {
                                    kernel.logD("WorkspaceSyncManager: $path server hash unknown, local unchanged → skipping")
                                    newSynced[path] = localHash
                                }
                            }
                            syncedHash == null -> {
                                // First sync: both exist but unknown baseline → server wins.
                                downloadFile(path, serverItem, rawKey, api)
                                newSynced[path] = serverHash
                            }
                            localHash == syncedHash -> {
                                // Local unchanged, server changed → download.
                                downloadFile(path, serverItem, rawKey, api)
                                newSynced[path] = serverHash
                            }
                            serverHash == syncedHash -> {
                                // Server unchanged, local changed → upload.
                                if (pullOnly) {
                                    kernel.logD("WorkspaceSyncManager: $path local changed but pull-only, skipping upload")
                                } else {
                                    val bytes = localBytesMap[path]!!
                                    uploadFile(path, localHash, bytes, workspaceId, rawKey, api)
                                    newSynced[path] = localHash
                                }
                            }
                            else -> {
                                // Both changed independently → server wins (last-write-wins policy).
                                kernel.logW("WorkspaceSyncManager: conflict on $path — server wins")
                                downloadFile(path, serverItem, rawKey, api)
                                newSynced[path] = serverHash
                            }
                        }
                    }

                    // ── Only on server ────────────────────────────────────────
                    serverItem != null && localHash == null -> {
                        if (syncedHash == null) {
                            // New file from server → download.
                            val downloadedHash = downloadFile(path, serverItem, rawKey, api)
                            newSynced[path] = serverHash ?: downloadedHash
                        } else {
                            // Was synced before, now missing locally → deleted locally → delete on server.
                            if (pullOnly) {
                                kernel.logD("WorkspaceSyncManager: $path deleted locally, but pull-only — skipping server delete")
                            } else {
                                kernel.logI("WorkspaceSyncManager: $path deleted locally, removing from server")
                                api.deleteWorkspaceFile(workspaceId, serverItem.fileId)
                                newSynced.remove(path)
                            }
                        }
                    }

                    // ── Only local ────────────────────────────────────────────
                    serverItem == null && localHash != null -> {
                        if (syncedHash == null) {
                            // New local file → upload.
                            if (pullOnly) {
                                kernel.logD("WorkspaceSyncManager: $path new local file, but pull-only — skipping upload")
                            } else {
                                val bytes = localBytesMap[path]!!
                                uploadFile(path, localHash, bytes, workspaceId, rawKey, api)
                                newSynced[path] = localHash
                            }
                        } else if (localHash == syncedHash) {
                            // Local unchanged, server deleted → delete locally.
                            kernel.logI("WorkspaceSyncManager: $path deleted on server, removing locally")
                            kernel.sendRequest<Unit>("org.twonote.io", "workspace.delete", org.twonote.api.models.FileOperation(path)).getOrThrow()
                            newSynced.remove(path)
                        } else {
                            // Local was modified after server deleted → re-upload.
                            if (pullOnly) {
                                kernel.logD("WorkspaceSyncManager: $path modified after server delete, but pull-only — skipping re-upload")
                            } else {
                                kernel.logI("WorkspaceSyncManager: $path deleted on server but modified locally — re-uploading")
                                val bytes = localBytesMap[path]!!
                                uploadFile(path, localHash, bytes, workspaceId, rawKey, api)
                                newSynced[path] = localHash
                            }
                        }
                    }

                    // ── Only in lastSynced (deleted on both sides) ────────────
                    else -> {
                        newSynced.remove(path)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                kernel.logE("WorkspaceSyncManager: error processing $path", e)
                // Leave newSynced[path] unchanged — retry next cycle.
            }
        }

        stateStore.saveWorkspaceSyncedFiles(workspaceId, newSynced)
        kernel.logD("WorkspaceSyncManager: done for workspaceId=$workspaceId")
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Download, decrypt and write [path]. Returns the SHA-256 hex hash of the plaintext
     * so callers can record the correct synced hash even when [WorkspaceFileItem.contentHash]
     * is null (pre-V9 server records).
     */
    private suspend fun downloadFile(
        path: String,
        serverItem: WorkspaceFileItem,
        rawKey: ByteArray,
        api: SyncApi,
    ): String {
        kernel.logI("WorkspaceSyncManager: downloading $path (hash=${serverItem.contentHash?.take(8)}…)")
        val ciphertext = api.downloadWorkspaceFile(serverItem.presignedGetUrl)
        val plaintext  = SyncCrypto.decryptNote(rawKey, ciphertext)
        kernel.sendRequest<Unit>("org.twonote.io", "workspace.writeBytes", FileWriteBytesRequest(path, plaintext)).getOrThrow()
        val downloadedHash = SyncCrypto.sha256Hex(plaintext)
        kernel.logI("WorkspaceSyncManager: wrote $path (${plaintext.size}B) hash=${downloadedHash.take(8)}…")
        kernel.publishEvent("file_changed", FileEvent("write", path, source = "org.twonote.sync"))
        return downloadedHash
    }

    private suspend fun uploadFile(
        path: String,
        contentHash: String,
        plaintext: ByteArray,
        workspaceId: String,
        rawKey: ByteArray,
        api: SyncApi,
    ) {
        kernel.logI("WorkspaceSyncManager: uploading $path (hash=${contentHash.take(8)}…)")
        val encrypted = SyncCrypto.encryptNote(rawKey, plaintext)
        val prepare   = api.prepareWorkspaceFile(workspaceId, path, contentHash)
        try {
            api.uploadWorkspaceFile(prepare.presignedPutUrl, encrypted)
        } catch (e: Exception) {
            kernel.logW("WorkspaceSyncManager: S3 upload failed for $path — rolling back DB record ${prepare.fileId}")
            try { api.deleteWorkspaceFile(workspaceId, prepare.fileId) } catch (rb: Exception) {
                kernel.logW("WorkspaceSyncManager: rollback delete also failed for ${prepare.fileId}: ${rb.message}")
            }
            throw e
        }
        kernel.logI("WorkspaceSyncManager: uploaded $path (${plaintext.size}B plain / ${encrypted.size}B enc)")
    }

    /**
     * Return the raw workspace AES key, fetching and caching it from the server
     * if not already cached. Generates and uploads a new key when none exists yet.
     */
    private suspend fun resolveWorkspaceKey(
        workspaceId: String,
        api: SyncApi,
        vaultCreds: StateStore.VaultCredentials,
        hasServerFiles: Boolean,
    ): ByteArray {
        val cached = stateStore.loadWorkspaceKey(workspaceId)
        if (cached != null) {
            kernel.logD("WorkspaceSyncManager: using cached workspace key for $workspaceId")
            return decodeBase64(cached)
        }

        kernel.logD("WorkspaceSyncManager: fetching workspace key from server for $workspaceId")
        val keyResp = api.getWorkspaceKeyOrNull(workspaceId)

        if (keyResp != null) {
            val encKey     = decodeBase64(keyResp.encryptedKey)
            val privKeyDer = decodeBase64(
                stateStore.loadSessionPrivateKey()
                    ?: error("Vault locked — call unlockVault() first")
            )
            val rawKey = SyncCrypto.decryptNoteKey(encKey, privKeyDer)
            stateStore.saveWorkspaceKey(workspaceId, encodeBase64(rawKey))
            kernel.logI("WorkspaceSyncManager: loaded and cached workspace key for $workspaceId")
            return rawKey
        }

        if (hasServerFiles) {
            error("Workspace key missing on server for $workspaceId while encrypted files already exist — aborting to avoid key overwrite")
        }

        // No key on server yet and no files exist — generate, upload, cache.
        kernel.logI("WorkspaceSyncManager: generating workspace key for $workspaceId")
        val rawKey    = SyncCrypto.generateNoteKey()
        val pubKeyDer = decodeBase64(vaultCreds.publicKey)
        val encKey    = SyncCrypto.encryptNoteKey(rawKey, pubKeyDer)
        api.putWorkspaceKey(workspaceId, encodeBase64(encKey))
        stateStore.saveWorkspaceKey(workspaceId, encodeBase64(rawKey))
        kernel.logI("WorkspaceSyncManager: uploaded new workspace key for $workspaceId")
        return rawKey
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun decodeBase64(s: String): ByteArray = kotlin.io.encoding.Base64.decode(s)

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun encodeBase64(b: ByteArray): String = kotlin.io.encoding.Base64.encode(b)
}
