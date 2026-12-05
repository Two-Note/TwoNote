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
 * Contract for all TwoNote sync REST operations.
 * Extracted as an interface so sync coordinators can be unit-tested with fakes.
 */
internal interface SyncApi {
    suspend fun uploadKeys(req: UploadKeysRequest)
    suspend fun getUserKeys(): UserKeysResponse
    suspend fun getUserKeysOrNull(): UserKeysResponse?
    suspend fun getPublicKey(userId: String): PublicKeyResponse

    suspend fun listWorkspaces(): List<WorkspaceResponse>
    suspend fun createWorkspace(name: String): WorkspaceResponse

    suspend fun registerNote(workspaceId: String, path: String): RegisterNoteResponse
    suspend fun listNotes(workspaceId: String): List<NoteListItem>
    suspend fun deleteNote(noteId: String): Boolean

    suspend fun uploadNoteKey(noteId: String, encryptedKey: String)
    suspend fun getNoteKey(noteId: String): NoteKeyResponse?

    suspend fun pushUpdate(noteId: String, deviceId: String, ciphertext: ByteArray): PushUpdateResponse
    suspend fun pullUpdates(
        noteId: String,
        afterSeq: Long = 0L,
        limit: Int = DEFAULT_PULL_PAGE_LIMIT,
    ): List<NoteUpdateDto>

    suspend fun getLatestSnapshot(noteId: String): SnapshotResponse?
    suspend fun prepareSnapshot(noteId: String): PrepareSnapshotResponse
    suspend fun confirmSnapshot(noteId: String, snapshotId: String, seqUpTo: Long)
    suspend fun downloadSnapshot(presignedGetUrl: String): ByteArray
    suspend fun uploadSnapshot(presignedPutUrl: String, bytes: ByteArray)

    suspend fun getWorkspaceKeyOrNull(workspaceId: String): WorkspaceKeyResponse?
    suspend fun putWorkspaceKey(workspaceId: String, encryptedKey: String)
    suspend fun listWorkspaceFiles(workspaceId: String): List<WorkspaceFileItem>
    suspend fun prepareWorkspaceFile(workspaceId: String, path: String, contentHash: String): PrepareWorkspaceFileResponse
    suspend fun deleteWorkspaceFile(workspaceId: String, fileId: String)
    suspend fun uploadWorkspaceFile(presignedPutUrl: String, bytes: ByteArray)
    suspend fun downloadWorkspaceFile(presignedGetUrl: String): ByteArray

    fun close() {}

    companion object {
        const val DEFAULT_PULL_PAGE_LIMIT = 500
    }
}

/**
 * Thin Ktor-based client for all TwoNote sync REST endpoints.
 *
 * Accepts a dynamic [baseUrlProvider] and [tokenProvider] and can share a single
 * [HttpClient] across the entire sync engine lifecycle.
 * Throws [SyncApiException] on non-2xx responses.
 */
internal class SyncApiClient(
    private val baseUrlProvider: suspend () -> String,
    private val tokenProvider: suspend () -> String,
    private val http: HttpClient = createDefaultHttpClient(),
    private val ownsHttpClient: Boolean = false,
) : SyncApi {

    constructor(baseUrl: String, token: String) : this(
        baseUrlProvider = { baseUrl },
        tokenProvider = { token },
        http = createDefaultHttpClient(),
        ownsHttpClient = true,
    )

    // ── User Keys ─────────────────────────────────────────────────────────────

    override suspend fun uploadKeys(req: UploadKeysRequest) {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        http.post("$baseUrl/api/user/keys") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(req)
        }.expect2xx("POST /api/user/keys")
    }

    override suspend fun getUserKeys(): UserKeysResponse {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.get("$baseUrl/api/user/keys") {
            bearerAuth(token)
        }.expect2xx("GET /api/user/keys").body()
    }

    /**
     * Returns the user's existing keys, or null if none exist yet (HTTP 404).
     * Throws [SyncApiException] on any other error.
     */
    override suspend fun getUserKeysOrNull(): UserKeysResponse? {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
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

    override suspend fun getPublicKey(userId: String): PublicKeyResponse {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.get("$baseUrl/api/users/$userId/pubkey") {
            bearerAuth(token)
        }.expect2xx("GET /api/users/$userId/pubkey").body()
    }

    // ── Workspaces ────────────────────────────────────────────────────────────

    override suspend fun listWorkspaces(): List<WorkspaceResponse> {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.get("$baseUrl/api/workspaces") {
            bearerAuth(token)
        }.expect2xx("GET /api/workspaces").body()
    }

    override suspend fun createWorkspace(name: String): WorkspaceResponse {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.post("$baseUrl/api/workspaces") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(CreateWorkspaceRequest(name))
        }.expect2xx("POST /api/workspaces").body()
    }

    // ── Notes ─────────────────────────────────────────────────────────────────

    override suspend fun registerNote(workspaceId: String, path: String): RegisterNoteResponse {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.post("$baseUrl/api/workspaces/$workspaceId/notes") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(RegisterNoteRequest(path))
        }.expect2xx("POST /api/workspaces/$workspaceId/notes").body()
    }

    override suspend fun listNotes(workspaceId: String): List<NoteListItem> {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.get("$baseUrl/api/workspaces/$workspaceId/notes") {
            bearerAuth(token)
        }.expect2xx("GET /api/workspaces/$workspaceId/notes").body()
    }

    /**
     * Returns true if the note was deleted on the server.
     * Returns false if the server returned 403 or 404 (stale note ID — clean up locally, no-op).
     * Throws [SyncApiException] for all other non-2xx responses.
     *
     * Note: 403/404 are handled here rather than via exception catch in the caller because
     * Kotlin/Wasm coroutines do not reliably match user-defined exception subclasses in catch
     * clauses — the typed catch falls through to the generic Exception handler.
     */
    override suspend fun deleteNote(noteId: String): Boolean {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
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

    override suspend fun uploadNoteKey(noteId: String, encryptedKey: String) {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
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
    override suspend fun getNoteKey(noteId: String): NoteKeyResponse? {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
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
    override suspend fun pushUpdate(
        noteId: String,
        deviceId: String,
        ciphertext: ByteArray,
    ): PushUpdateResponse {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        val b64 = encodeBase64(ciphertext)
        return http.post("$baseUrl/api/notes/$noteId/updates") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(PushUpdateRequest(
                deviceId   = deviceId,
                nonce      = "",
                ciphertext = b64,
            ))
        }.expect2xx("POST /api/notes/$noteId/updates").body()
    }

    /**
     * Fetch updates for [noteId] with `seq > afterSeq`, up to [limit] rows.
     */
    override suspend fun pullUpdates(noteId: String, afterSeq: Long, limit: Int): List<NoteUpdateDto> {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.get("$baseUrl/api/notes/$noteId/updates") {
            bearerAuth(token)
            parameter("since", afterSeq)
            parameter("limit", limit)
        }.expect2xx("GET /api/notes/$noteId/updates").body()
    }

    // ── Snapshots ─────────────────────────────────────────────────────────────

    /**
     * Fetch the latest confirmed snapshot for [noteId], or null if none exists.
     * Returns null on HTTP 204 (note exists, no snapshot yet) or 404 (legacy).
     */
    override suspend fun getLatestSnapshot(noteId: String): SnapshotResponse? {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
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
    override suspend fun prepareSnapshot(noteId: String): PrepareSnapshotResponse {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.post("$baseUrl/api/notes/$noteId/snapshot/prepare") {
            bearerAuth(token)
        }.expect2xx("POST /api/notes/$noteId/snapshot/prepare").body()
    }

    /**
     * Confirm that the snapshot has been uploaded to S3.
     */
    override suspend fun confirmSnapshot(noteId: String, snapshotId: String, seqUpTo: Long) {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        http.post("$baseUrl/api/notes/$noteId/snapshot/confirm") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(ConfirmSnapshotRequest(snapshotId, seqUpTo))
        }.expect2xx("POST /api/notes/$noteId/snapshot/confirm")
    }

    /**
     * Download snapshot bytes from the presigned GET URL.
     */
    override suspend fun downloadSnapshot(presignedGetUrl: String): ByteArray =
        http.get(presignedGetUrl)
            .expect2xx("GET presigned snapshot")
            .body()

    /**
     * Upload snapshot bytes to the presigned PUT URL.
     */
    override suspend fun uploadSnapshot(presignedPutUrl: String, bytes: ByteArray) {
        http.put(presignedPutUrl) {
            contentType(ContentType.Application.OctetStream)
            setBody(bytes)
        }.expect2xx("PUT presigned snapshot")
    }

    // ── Workspace Keys ────────────────────────────────────────────────────────

    /** Returns the encrypted workspace key for the calling user, or null if not set. */
    override suspend fun getWorkspaceKeyOrNull(workspaceId: String): WorkspaceKeyResponse? {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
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
    override suspend fun putWorkspaceKey(workspaceId: String, encryptedKey: String) {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        http.put("$baseUrl/api/workspaces/$workspaceId/key") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(WorkspaceKeyRequest(encryptedKey))
        }.expect2xx("PUT /api/workspaces/$workspaceId/key")
    }

    // ── Workspace Files ───────────────────────────────────────────────────────

    /** List all binary files registered in the workspace. */
    override suspend fun listWorkspaceFiles(workspaceId: String): List<WorkspaceFileItem> {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.get("$baseUrl/api/workspaces/$workspaceId/files") {
            bearerAuth(token)
        }.expect2xx("GET /api/workspaces/$workspaceId/files").body()
    }

    /**
     * Upsert a file record on the server and get a presigned PUT URL.
     */
    override suspend fun prepareWorkspaceFile(
        workspaceId: String,
        path: String,
        contentHash: String,
    ): PrepareWorkspaceFileResponse {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        return http.post("$baseUrl/api/workspaces/$workspaceId/files/prepare") {
            bearerAuth(token)
            parameter("path", path)
            parameter("hash", contentHash)
        }.expect2xx("POST /api/workspaces/$workspaceId/files/prepare").body()
    }

    /** Hard-delete a workspace file record. */
    override suspend fun deleteWorkspaceFile(workspaceId: String, fileId: String) {
        val baseUrl = baseUrlProvider()
        val token = tokenProvider()
        http.delete("$baseUrl/api/workspaces/$workspaceId/files/$fileId") {
            bearerAuth(token)
        }.expect2xx("DELETE /api/workspaces/$workspaceId/files/$fileId")
    }

    /** Upload binary file bytes to a presigned PUT URL. */
    override suspend fun uploadWorkspaceFile(presignedPutUrl: String, bytes: ByteArray) {
        http.put(presignedPutUrl) {
            contentType(ContentType.Application.OctetStream)
            setBody(bytes)
        }.expect2xx("PUT presigned workspace file")
    }

    /** Download binary file bytes from a presigned GET URL. */
    override suspend fun downloadWorkspaceFile(presignedGetUrl: String): ByteArray =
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

    override fun close() {
        if (ownsHttpClient) http.close()
    }

    companion object {
        fun createDefaultHttpClient(): HttpClient = HttpClient {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 15000
                connectTimeoutMillis = 15000
                socketTimeoutMillis = 15000
            }
        }
    }
}

/** Thrown when the sync server returns a non-2xx response. */
class SyncApiException(
    val statusCode: Int,
    override val message: String,
) : Exception(message)
