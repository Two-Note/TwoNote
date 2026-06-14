package org.twonote.plugins.sync

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.json.Json
import org.twonote.sync.api.*

/**
 * Thin Ktor-based client for all TwoNote sync REST endpoints.
 *
 * The bearer [token] is sent on every authenticated request.
 * Throws [SyncApiException] on non-2xx responses.
 */
internal class SyncApiClient(
    private val baseUrl: String,
    private val token: String,
) {
    private val http = HttpClient {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 15000
            connectTimeoutMillis = 15000
            socketTimeoutMillis = 15000
        }
    }

    // ── User Keys ─────────────────────────────────────────────────────────────

    suspend fun uploadKeys(req: UploadKeysRequest) {
        http.post("$baseUrl/api/user/keys") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(req)
        }.expect2xx("POST /api/user/keys")
    }

    suspend fun getUserKeys(): UserKeysResponse =
        http.get("$baseUrl/api/user/keys") {
            bearerAuth(token)
        }.expect2xx("GET /api/user/keys").body()

    /**
     * Returns the user's existing keys, or null if none exist yet (HTTP 404).
     * Throws [SyncApiException] on any other error.
     */
    suspend fun getUserKeysOrNull(): UserKeysResponse? {
        val response = http.get("$baseUrl/api/user/keys") { bearerAuth(token) }
        return when {
            response.status.isSuccess() -> response.body()
            response.status.value == 404 -> null
            else -> throw SyncApiException(
                statusCode = response.status.value,
                message    = "[GET /api/user/keys] HTTP ${response.status.value}: ${response.bodyAsText()}",
            )
        }
    }

    suspend fun getPublicKey(userId: String): PublicKeyResponse =
        http.get("$baseUrl/api/users/$userId/pubkey") {
            bearerAuth(token)
        }.expect2xx("GET /api/users/$userId/pubkey").body()

    // ── Workspaces ────────────────────────────────────────────────────────────

    suspend fun listWorkspaces(): List<WorkspaceResponse> =
        http.get("$baseUrl/api/workspaces") {
            bearerAuth(token)
        }.expect2xx("GET /api/workspaces").body()

    suspend fun createWorkspace(name: String): WorkspaceResponse =
        http.post("$baseUrl/api/workspaces") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(CreateWorkspaceRequest(name))
        }.expect2xx("POST /api/workspaces").body()

    // ── Notes ─────────────────────────────────────────────────────────────────

    suspend fun registerNote(workspaceId: String, path: String): RegisterNoteResponse =
        http.post("$baseUrl/api/workspaces/$workspaceId/notes") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(RegisterNoteRequest(path))
        }.expect2xx("POST /api/workspaces/$workspaceId/notes").body()

    suspend fun listNotes(workspaceId: String): List<NoteListItem> =
        http.get("$baseUrl/api/workspaces/$workspaceId/notes") {
            bearerAuth(token)
        }.expect2xx("GET /api/workspaces/$workspaceId/notes").body()

    /**
     * Returns true if the note was deleted on the server.
     * Returns false if the server returned 403 or 404 (stale note ID — clean up locally, no-op).
     * Throws [SyncApiException] for all other non-2xx responses.
     *
     * Note: 403/404 are handled here rather than via exception catch in the caller because
     * Kotlin/Wasm coroutines do not reliably match user-defined exception subclasses in catch
     * clauses — the typed catch falls through to the generic Exception handler.
     */
    suspend fun deleteNote(noteId: String): Boolean {
        val response = http.delete("$baseUrl/api/notes/$noteId") {
            bearerAuth(token)
        }
        return when {
            response.status.isSuccess() -> true
            response.status.value == 403 || response.status.value == 404 -> false
            else -> throw SyncApiException(
                statusCode = response.status.value,
                message    = "[DELETE /api/notes/$noteId] HTTP ${response.status.value}: ${response.bodyAsText()}",
            )
        }
    }

    // ── Note Keys ─────────────────────────────────────────────────────────────

    suspend fun uploadNoteKey(noteId: String, encryptedKey: String) {
        http.put("$baseUrl/api/notes/$noteId/key") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(NoteKeyRequest(encryptedKey))
        }.expect2xx("PUT /api/notes/$noteId/key")
    }

    /**
     * Returns the note key, or null if not found (HTTP 404).
     * Throws [SyncApiException] on any other error.
     *
     * Note: 404 is handled inline (not via typed catch in the caller) because
     * Kotlin/Wasm coroutines do not reliably match user-defined exception
     * subclasses in catch clauses.
     */
    suspend fun getNoteKey(noteId: String): NoteKeyResponse? {
        val response = http.get("$baseUrl/api/notes/$noteId/key") { bearerAuth(token) }
        return when {
            response.status.isSuccess() -> response.body()
            response.status.value == 404 -> null
            else -> throw SyncApiException(
                statusCode = response.status.value,
                message    = "[GET /api/notes/$noteId/key] HTTP ${response.status.value}: ${response.bodyAsText()}",
            )
        }
    }

    // ── CRDT Updates ──────────────────────────────────────────────────────────

    /**
     * Push a CRDT update for [noteId].
     * The [ciphertext] bytes are base64-encoded here before sending.
     */
    suspend fun pushUpdate(
        noteId: String,
        deviceId: String,
        ciphertext: ByteArray,
    ): PushUpdateResponse {
        val b64 = encodeBase64(ciphertext)
        return http.post("$baseUrl/api/notes/$noteId/updates") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(PushUpdateRequest(
                deviceId   = deviceId,
                nonce      = "",          // server generates nonce in current design
                ciphertext = b64,
            ))
        }.expect2xx("POST /api/notes/$noteId/updates").body()
    }

    /**
     * Fetch all updates for [noteId] with seq > [afterSeq].
     */
    suspend fun pullUpdates(noteId: String, afterSeq: Long = 0L): List<NoteUpdateDto> =
        http.get("$baseUrl/api/notes/$noteId/updates") {
            bearerAuth(token)
            parameter("since", afterSeq)
        }.expect2xx("GET /api/notes/$noteId/updates").body()

    // ── Snapshots ─────────────────────────────────────────────────────────────

    /**
     * Fetch the latest confirmed snapshot for [noteId], or null if none exists.
     * Returns null on HTTP 204 (note exists, no snapshot yet) or 404 (legacy).
     */
    suspend fun getLatestSnapshot(noteId: String): SnapshotResponse? {
        val response = http.get("$baseUrl/api/notes/$noteId/snapshot") {
            bearerAuth(token)
        }
        if (response.status == HttpStatusCode.NoContent) return null
        if (response.status == HttpStatusCode.NotFound) return null
        response.expect2xx("GET /api/notes/$noteId/snapshot")
        return response.body()
    }

    /**
     * Request a presigned PUT URL to upload a new snapshot.
     */
    suspend fun prepareSnapshot(noteId: String): PrepareSnapshotResponse =
        http.post("$baseUrl/api/notes/$noteId/snapshot/prepare") {
            bearerAuth(token)
        }.expect2xx("POST /api/notes/$noteId/snapshot/prepare").body()

    /**
     * Confirm that the snapshot has been uploaded to S3.
     */
    suspend fun confirmSnapshot(noteId: String, snapshotId: String, seqUpTo: Long) {
        http.post("$baseUrl/api/notes/$noteId/snapshot/confirm") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(ConfirmSnapshotRequest(snapshotId, seqUpTo))
        }.expect2xx("POST /api/notes/$noteId/snapshot/confirm")
    }

    /**
     * Download snapshot bytes from the presigned GET URL.
     */
    suspend fun downloadSnapshot(presignedGetUrl: String): ByteArray =
        http.get(presignedGetUrl)
            .expect2xx("GET presigned snapshot")
            .body()

    /**
     * Upload snapshot bytes to the presigned PUT URL.
     */
    suspend fun uploadSnapshot(presignedPutUrl: String, bytes: ByteArray) {
        http.put(presignedPutUrl) {
            contentType(ContentType.Application.OctetStream)
            setBody(bytes)
        }.expect2xx("PUT presigned snapshot")
    }

    // ── Workspace Keys ────────────────────────────────────────────────────────

    /** Returns the encrypted workspace key for the calling user, or null if not set. */
    suspend fun getWorkspaceKeyOrNull(workspaceId: String): WorkspaceKeyResponse? {
        val response = http.get("$baseUrl/api/workspaces/$workspaceId/key") {
            bearerAuth(token)
        }
        return when {
            response.status.isSuccess() -> response.body()
            response.status.value == 404 -> null
            else -> throw SyncApiException(
                statusCode = response.status.value,
                message    = "[GET /api/workspaces/$workspaceId/key] HTTP ${response.status.value}: ${response.bodyAsText()}",
            )
        }
    }

    /** Upload / replace the encrypted workspace key for the calling user. */
    suspend fun putWorkspaceKey(workspaceId: String, encryptedKey: String) {
        http.put("$baseUrl/api/workspaces/$workspaceId/key") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(WorkspaceKeyRequest(encryptedKey))
        }.expect2xx("PUT /api/workspaces/$workspaceId/key")
    }

    // ── Workspace Files ───────────────────────────────────────────────────────

    /** List all binary files registered in the workspace. */
    suspend fun listWorkspaceFiles(workspaceId: String): List<WorkspaceFileItem> =
        http.get("$baseUrl/api/workspaces/$workspaceId/files") {
            bearerAuth(token)
        }.expect2xx("GET /api/workspaces/$workspaceId/files").body()

    /**
     * Upsert a file record on the server and get a presigned PUT URL.
     *
     * [path] is the filename (top-level only, no subdirectories).
     * [contentHash] is the hex SHA-256 of the plaintext content — always send it so the
     * server can expose the hash to other devices.
     */
    suspend fun prepareWorkspaceFile(
        workspaceId: String,
        path: String,
        contentHash: String,
    ): PrepareWorkspaceFileResponse =
        http.post("$baseUrl/api/workspaces/$workspaceId/files/prepare") {
            bearerAuth(token)
            parameter("path", path)
            parameter("hash", contentHash)
        }.expect2xx("POST /api/workspaces/$workspaceId/files/prepare").body()

    /** Hard-delete a workspace file record. The S3 object is orphaned (acceptable for v2). */
    suspend fun deleteWorkspaceFile(workspaceId: String, fileId: String) {
        http.delete("$baseUrl/api/workspaces/$workspaceId/files/$fileId") {
            bearerAuth(token)
        }.expect2xx("DELETE /api/workspaces/$workspaceId/files/$fileId")
    }

    /** Upload binary file bytes to a presigned PUT URL. */
    suspend fun uploadWorkspaceFile(presignedPutUrl: String, bytes: ByteArray) {
        http.put(presignedPutUrl) {
            contentType(ContentType.Application.OctetStream)
            setBody(bytes)
        }.expect2xx("PUT presigned workspace file")
    }

    /** Download binary file bytes from a presigned GET URL. */
    suspend fun downloadWorkspaceFile(presignedGetUrl: String): ByteArray =
        http.get(presignedGetUrl)
            .expect2xx("GET presigned workspace file")
            .body()

    // ── Helpers ───────────────────────────────────────────────────────────────

    private suspend fun HttpResponse.expect2xx(label: String): HttpResponse {
        if (!status.isSuccess()) {
            throw SyncApiException(
                statusCode = status.value,
                message    = "[$label] HTTP ${status.value}: ${bodyAsText()}",
            )
        }
        return this
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun encodeBase64(bytes: ByteArray): String =
        kotlin.io.encoding.Base64.encode(bytes)

    fun close() = http.close()
}

/** Thrown when the sync server returns a non-2xx response. */
class SyncApiException(
    val statusCode: Int,
    override val message: String,
) : Exception(message)
