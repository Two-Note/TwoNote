package org.twonote.plugins.sync

import com.benasher44.uuid.uuid4
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.getSecret
import org.twonote.api.extensions.setSecret

private val stateJson = Json { ignoreUnknownKeys = true }

/**
 * Persists per-note CRDT state vectors and vault credentials using kernel secrets.
 *
 * Secret keys:
 * - `sync_sv_<noteId>`     — base64-encoded Yrs state vector for that note
 * - `sync_doc_<noteId>`    — base64-encoded full Yrs document state (op log) for that note
 * - `sync_vault_pub`       — base64-encoded RSA public key DER
 * - `sync_vault_priv_enc`  — base64-encoded PBKDF2-wrapped RSA private key (passphrase path)
 * - `sync_vault_priv_rec`  — base64-encoded PBKDF2-wrapped RSA private key (recovery path)
 * - `sync_vault_salt`      — base64-encoded PBKDF2 salt for passphrase wrapping
 * - `sync_vault_rec_salt`  — base64-encoded PBKDF2 salt for recovery wrapping
 * - `sync_vault_iters`     — PBKDF2 iteration count (int, stored as string)
 * - `sync_interval_secs`   — poll interval in seconds (int, stored as string)
 * - `sync_workspace_id`    — the server workspace ID (UUID string)
 */
class StateStore(private val kernel: TwoNoteKernel) {

    // ── State vectors ────────────────────────────────────────────────────────

    /** Persist the Yrs state vector (raw bytes) for a note. */
    suspend fun saveStateVector(noteId: String, sv: ByteArray) {
        kernel.setSecret("sync_sv_$noteId", encodeBase64(sv))
    }

    /** Load the persisted state vector for a note, or null if never synced. */
    suspend fun loadStateVector(noteId: String): ByteArray? {
        val b64 = kernel.getSecret<String>("sync_sv_$noteId").getOrNull()
        if (b64.isNullOrBlank()) return null
        return try { decodeBase64(b64) } catch (_: Exception) { null }
    }

    // ── Full document state ──────────────────────────────────────────────────

    /**
     * Persist the full Yrs op log for a note so it can be restored after an app restart.
     *
     * This prevents the ghost re-insertion bug where a fresh [NoteDocument] with a new
     * clientId re-encodes the entire file content as new ops and pushes them to the server,
     * causing content duplication.
     */
    suspend fun saveDocState(noteId: String, state: ByteArray) {
        kernel.setSecret("sync_doc_$noteId", encodeBase64(state))
    }

    /** Load the persisted full Yrs document state, or null if never saved. */
    suspend fun loadDocState(noteId: String): ByteArray? {
        val b64 = kernel.getSecret<String>("sync_doc_$noteId").getOrNull()
        if (b64.isNullOrBlank()) return null
        return try { decodeBase64(b64) } catch (_: Exception) { null }
    }

    // ── Vault credentials ────────────────────────────────────────────────────

    @Serializable
    data class VaultCredentials(
        val publicKey:               String, // base64 DER
        val encryptedPrivateKey:     String, // base64 — wrapped with passphrase PBKDF2 key
        val kdfSalt:                 String, // base64
        val kdfIterations:           Int,
        val recoveryEncryptedPrivKey: String, // base64 — wrapped with recovery PBKDF2 key
        val recoveryKdfSalt:         String, // base64
    )

    suspend fun saveVaultCredentials(creds: VaultCredentials) {
        kernel.setSecret(VAULT_SECRET_KEY, stateJson.encodeToString(creds))
    }

    suspend fun loadVaultCredentials(): VaultCredentials? {
        val raw = kernel.getSecret<String>(VAULT_SECRET_KEY).getOrNull() ?: return null
        return try { stateJson.decodeFromString(raw) } catch (_: Exception) { null }
    }

    fun isVaultSetup(creds: VaultCredentials?) = creds != null

    // ── Misc settings ────────────────────────────────────────────────────────

    suspend fun saveSyncInterval(seconds: Int) {
        kernel.setSecret(SYNC_INTERVAL_KEY, seconds.toString())
    }

    suspend fun loadSyncInterval(default: Int = 30): Int {
        val raw = kernel.getSecret<String>(SYNC_INTERVAL_KEY).getOrNull() ?: return default
        return raw.toIntOrNull() ?: default
    }

    suspend fun saveWorkspaceId(workspaceId: String?) {
        if (workspaceId == null) {
            kernel.setSecret(WORKSPACE_ID_KEY, "")
        } else {
            kernel.setSecret(WORKSPACE_ID_KEY, workspaceId)
        }
    }

    suspend fun loadWorkspaceId(): String? {
        val raw = kernel.getSecret<String>(WORKSPACE_ID_KEY).getOrNull()
        return if (raw.isNullOrBlank()) null else raw
    }

    /**
     * Returns a stable, persistent device identifier for this installation,
     * generating and storing a new UUID on first call.
     */
    suspend fun getOrCreateDeviceId(): String {
        val existing = kernel.getSecret<String>(DEVICE_ID_KEY).getOrNull()
        if (!existing.isNullOrBlank()) return existing
        val generated = "device-${uuid4()}"
        kernel.setSecret(DEVICE_ID_KEY, generated)
        return generated
    }

    // ── Per-note snapshot tracking ────────────────────────────────────────────

    suspend fun saveLastSnapshotSeq(noteId: String, seq: Long) {
        kernel.setSecret("sync_ss_$noteId", seq.toString())
    }

    suspend fun loadLastSnapshotSeq(noteId: String): Long {
        val raw = kernel.getSecret<String>("sync_ss_$noteId").getOrNull() ?: return 0L
        return raw.toLongOrNull() ?: 0L
    }

    // ── Per-note AES key cache ────────────────────────────────────────────────

    /** Cache the decrypted raw AES note key (base64) for fast re-use. */
    suspend fun saveNoteKey(noteId: String, rawKeyBase64: String) {
        kernel.setSecret("sync_nk_$noteId", rawKeyBase64)
    }

    suspend fun loadNoteKey(noteId: String): String? {
        val raw = kernel.getSecret<String>("sync_nk_$noteId").getOrNull()
        return if (raw.isNullOrBlank()) null else raw
    }

    /**
     * Clears all locally persisted state for a note (state vector, doc state,
     * last seq, last snapshot seq, and cached note key).
     * Call when a note is deleted so stale data doesn't linger.
     */
    suspend fun clearNoteState(noteId: String) {
        kernel.setSecret("sync_sv_$noteId", "")
        kernel.setSecret("sync_doc_$noteId", "")
        kernel.setSecret("sync_seq_$noteId", "")
        kernel.setSecret("sync_ss_$noteId", "")
        kernel.setSecret("sync_nk_$noteId", "")
    }

    /**
     * Clears only the CRDT-derived state (doc op log, state vector, last seq) for a note,
     * leaving the note key cache intact.  Forces a full re-pull from the server on the next
     * sync cycle, which rebuilds the CRDT and overwrites the local file with server content.
     *
     * Used by the migration that heals notes corrupted by pre-fix sync bugs.
     */
    suspend fun clearNoteDocState(noteId: String) {
        kernel.setSecret("sync_doc_$noteId", "")
        kernel.setSecret("sync_sv_$noteId", "")
        kernel.setSecret("sync_seq_$noteId", "")
    }

    // ── Migration version ─────────────────────────────────────────────────────

    suspend fun saveMigrationVersion(version: Int) {
        kernel.setSecret(MIGRATION_VERSION_KEY, version.toString())
    }

    suspend fun loadMigrationVersion(): Int {
        val raw = kernel.getSecret<String>(MIGRATION_VERSION_KEY).getOrNull() ?: return 0
        return raw.toIntOrNull() ?: 0
    }

    // ── Per-workspace synced-files snapshot ───────────────────────────────────

    /**
     * Persist the last-synced file snapshot for a workspace.
     * [files] maps relative file path → hex SHA-256 of plaintext content.
     */
    suspend fun saveWorkspaceSyncedFiles(workspaceId: String, files: Map<String, String>) {
        kernel.setSecret("sync_wsf_$workspaceId", stateJson.encodeToString(files))
    }

    /**
     * Load the last-synced file snapshot, or an empty map if never saved.
     */
    suspend fun loadWorkspaceSyncedFiles(workspaceId: String): Map<String, String> {
        val raw = kernel.getSecret<String>("sync_wsf_$workspaceId").getOrNull() ?: return emptyMap()
        return try { stateJson.decodeFromString(raw) } catch (_: Exception) { emptyMap() }
    }

    // ── Per-workspace AES key cache ───────────────────────────────────────────

    /** Cache the decrypted raw AES workspace key (base64) for fast re-use. */
    suspend fun saveWorkspaceKey(workspaceId: String, rawKeyBase64: String) {
        kernel.setSecret("sync_wk_$workspaceId", rawKeyBase64)
    }

    suspend fun loadWorkspaceKey(workspaceId: String): String? =
        kernel.getSecret<String>("sync_wk_$workspaceId").getOrNull()

    // ── Per-note last synced sequence number ─────────────────────────────────

    suspend fun saveLastSeq(noteId: String, seq: Long) {
        kernel.setSecret("sync_seq_$noteId", seq.toString())
    }

    suspend fun loadLastSeq(noteId: String): Long {
        val raw = kernel.getSecret<String>("sync_seq_$noteId").getOrNull() ?: return 0L
        return raw.toLongOrNull() ?: 0L
    }

    // ── In-session unlocked private key (NOT persisted across restarts) ───────

    /** Stores the unlocked private key DER (base64) in memory for the session duration. */
    private var _sessionPrivateKey: String? = null

    private val _sessionReady = MutableStateFlow(false)
    /** Emits `true` when the vault has been unlocked this session, `false` after lock. */
    val sessionReady: StateFlow<Boolean> = _sessionReady.asStateFlow()

    fun unlockSession(privateKeyBase64: String) {
        _sessionPrivateKey = privateKeyBase64
        _sessionReady.value = true
    }
    fun lockSession() {
        _sessionPrivateKey = null
        _sessionReady.value = false
    }
    fun loadSessionPrivateKey(): String? = _sessionPrivateKey

    // ── Persisted private key (auto-unlock on restart) ────────────────────────

    /**
     * Persist the unwrapped RSA private key so the vault can be unlocked
     * automatically on app restart without re-entering the passphrase.
     *
     * The value is stored as a kernel secret (AES-256-GCM encrypted on disk).
     */
    suspend fun saveVaultPrivateKey(privateKeyBase64: String) {
        kernel.setSecret(VAULT_PRIV_KEY, privateKeyBase64)
    }

    /** Returns the persisted private key (base64 DER), or null if never saved. */
    suspend fun loadVaultPrivateKey(): String? =
        kernel.getSecret<String>(VAULT_PRIV_KEY).getOrNull()

    /** Clear the persisted private key (forces passphrase prompt on next restart). */
    suspend fun clearVaultPrivateKey() {
        kernel.setSecret(VAULT_PRIV_KEY, "")
    }

    /**
     * Clears all vault-level secrets and resets in-memory session state.
     *
     * Call when a stale vault is detected — e.g. a different OIDC user logs in
     * on a machine whose [secrets.dat] still holds a previous user's vault.
     * After this call [loadVaultCredentials] returns null and [sessionReady] is false.
     *
     * Per-note state ([sync_sv_*], [sync_nk_*], etc.) cannot be enumerated and is
     * left in place; it becomes harmlessly orphaned once [NoteIndex] is cleared.
     */
    suspend fun clearVaultState() {
        kernel.setSecret(VAULT_SECRET_KEY, "")
        kernel.setSecret(VAULT_PRIV_KEY, "")
        kernel.setSecret(WORKSPACE_ID_KEY, "")
        lockSession()
    }

    // ── Base64 helpers (Kotlin Multiplatform) ────────────────────────────────

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun encodeBase64(bytes: ByteArray): String =
        kotlin.io.encoding.Base64.encode(bytes)

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun decodeBase64(s: String): ByteArray =
        kotlin.io.encoding.Base64.decode(s)

    companion object {
        private const val VAULT_SECRET_KEY    = "sync_vault_creds"
        private const val VAULT_PRIV_KEY      = "sync_vault_priv_raw"
        private const val SYNC_INTERVAL_KEY   = "sync_interval_secs"
        private const val WORKSPACE_ID_KEY    = "sync_workspace_id"
        private const val DEVICE_ID_KEY       = "sync_device_id"
        private const val MIGRATION_VERSION_KEY = "sync_migration_version"
    }
}
