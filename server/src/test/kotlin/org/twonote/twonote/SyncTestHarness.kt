package org.twonote.twonote

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import org.twonote.models.ApiError
import org.twonote.plugins.configureSerialization
import org.twonote.plugins.configureStatusPages
import org.twonote.repositories.AccessDeniedException
import org.twonote.repositories.NoteKeyRepository
import org.twonote.repositories.NoteRepository
import org.twonote.repositories.NoteRow
import org.twonote.repositories.NoteSnapshotRepository
import org.twonote.repositories.NoteSnapshotRow
import org.twonote.repositories.NoteUpdateRepository
import org.twonote.repositories.NoteUpdateRow
import org.twonote.repositories.SyncRepositories
import org.twonote.repositories.UserKeyRepository
import org.twonote.repositories.UserKeyRow
import org.twonote.repositories.UserRepository
import org.twonote.repositories.UserRow
import org.twonote.repositories.WorkspaceFileRepository
import org.twonote.repositories.WorkspaceFileRow
import org.twonote.repositories.WorkspaceKeyRepository
import org.twonote.repositories.WorkspaceRepository
import org.twonote.repositories.WorkspaceRow
import org.twonote.routes.noteRoutes
import org.twonote.routes.noteUpdateRoutes
import org.twonote.routes.snapshotRoutes
import org.twonote.routes.syncUserKeyRoutes
import org.twonote.routes.workspaceFileRoutes
import org.twonote.routes.workspaceRoutes
import org.twonote.s3.ObjectStorageClient
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

internal class SyncTestHarness {
    private val secret = "test-secret-that-is-at-least-256-bits-long-for-hs256-testing"
    private val algorithm = Algorithm.HMAC256(secret)
    private val jwtVerifier = JWT.require(algorithm).withIssuer("test-issuer").build()

    val json = Json { ignoreUnknownKeys = true }

    val users = InMemoryUserRepository()
    val userKeys = InMemoryUserKeyRepository()
    val workspaces = InMemoryWorkspaceRepository()
    val workspaceKeys = InMemoryWorkspaceKeyRepository()
    val workspaceFiles = InMemoryWorkspaceFileRepository()
    val notes = InMemoryNoteRepository(workspaces)
    val noteKeys = InMemoryNoteKeyRepository()
    val noteUpdates = InMemoryNoteUpdateRepository()
    val noteSnapshots = InMemoryNoteSnapshotRepository()
    val s3 = FakeObjectStorageClient()

    val repos = SyncRepositories(
        users = users,
        userKeys = userKeys,
        workspaces = workspaces,
        workspaceKeys = workspaceKeys,
        workspaceFiles = workspaceFiles,
        notes = notes,
        noteKeys = noteKeys,
        noteUpdates = noteUpdates,
        noteSnapshots = noteSnapshots,
    )

    fun tokenFor(sub: String): String =
        JWT.create()
            .withIssuer("test-issuer")
            .withSubject(sub)
            .sign(algorithm)

    fun HttpRequestBuilder.bearer(sub: String) {
        header("Authorization", "Bearer ${tokenFor(sub)}")
    }

    fun Application.installSyncTestApp() {
        configureSerialization()
        configureStatusPages()
        install(Authentication) {
            jwt("auth-oidc") {
                verifier(jwtVerifier)
                validate { JWTPrincipal(it.payload) }
                challenge { _, _ ->
                    call.respond(
                        HttpStatusCode.Unauthorized,
                        ApiError(status = 401, code = "UNAUTHORIZED", message = "Token is missing or invalid"),
                    )
                }
            }
        }
        routing {
            syncUserKeyRoutes(repos.users, repos.userKeys)
            workspaceRoutes(repos.users, repos.workspaces)
            noteRoutes(repos.users, repos.workspaces, repos.notes, repos.noteKeys)
            noteUpdateRoutes(repos.users, repos.notes, repos.noteKeys, repos.noteUpdates)
            snapshotRoutes(repos.users, repos.notes, repos.noteSnapshots, s3)
            workspaceFileRoutes(repos.users, repos.workspaces, repos.workspaceKeys, repos.workspaceFiles, s3)
        }
    }
}

internal class FakeObjectStorageClient : ObjectStorageClient {
    val deletedKeys = mutableListOf<String>()

    override suspend fun presignedPutUrl(key: String, expirySeconds: Int): String =
        "https://s3.test/put/$key"

    override suspend fun presignedGetUrl(key: String, expirySeconds: Int): String =
        "https://s3.test/get/$key"

    override suspend fun deleteObject(key: String) {
        deletedKeys += key
    }
}

internal class InMemoryUserRepository : UserRepository {
    private val bySub = mutableMapOf<String, UserRow>()
    private val byId = mutableMapOf<UUID, UserRow>()

    override fun findOrCreateByOidcSub(sub: String): UserRow =
        bySub.getOrPut(sub) {
            UserRow(UUID.randomUUID(), sub).also { byId[it.id] = it }
        }

    override fun findById(id: UUID): UserRow? = byId[id]
}

internal class InMemoryUserKeyRepository : UserKeyRepository {
    private val store = mutableMapOf<UUID, UserKeyRow>()

    override fun insert(keys: UserKeyRow) {
        store[keys.userId] = keys
    }

    override fun update(keys: UserKeyRow): Boolean {
        if (keys.userId !in store) return false
        store[keys.userId] = keys
        return true
    }

    override fun findByUserId(userId: UUID): UserKeyRow? = store[userId]

    override fun findPublicKeyByUserId(userId: UUID): ByteArray? = store[userId]?.publicKey
}

internal class InMemoryWorkspaceRepository : WorkspaceRepository {
    private val workspaces = mutableMapOf<UUID, WorkspaceRow>()
    private val members = mutableMapOf<UUID, MutableSet<UUID>>()

    override fun create(ownerId: UUID, name: String): WorkspaceRow {
        val row = WorkspaceRow(UUID.randomUUID(), ownerId, name)
        workspaces[row.id] = row
        members.getOrPut(row.id) { mutableSetOf() }.add(ownerId)
        return row
    }

    fun addMember(workspaceId: UUID, userId: UUID) {
        members.getOrPut(workspaceId) { mutableSetOf() }.add(userId)
    }

    override fun listForUser(userId: UUID): List<WorkspaceRow> =
        workspaces.values.filter { userId in (members[it.id] ?: emptySet()) }

    override fun isMember(workspaceId: UUID, userId: UUID): Boolean =
        userId in (members[workspaceId] ?: emptySet())
}

internal class InMemoryWorkspaceKeyRepository : WorkspaceKeyRepository {
    private val store = mutableMapOf<Pair<UUID, UUID>, ByteArray>()

    override fun upsert(workspaceId: UUID, userId: UUID, encryptedKey: ByteArray) {
        store[workspaceId to userId] = encryptedKey
    }

    override fun findKey(workspaceId: UUID, userId: UUID): ByteArray? = store[workspaceId to userId]
}

internal class InMemoryWorkspaceFileRepository : WorkspaceFileRepository {
    private val store = mutableMapOf<UUID, WorkspaceFileRow>()

    override fun upsertFile(
        id: UUID,
        workspaceId: UUID,
        path: String,
        s3Key: String,
        contentHash: String?,
    ): WorkspaceFileRow {
        val existing = store.values.firstOrNull { it.workspaceId == workspaceId && it.path == path }
        return if (existing != null) {
            val updated = existing.copy(contentHash = contentHash)
            store[existing.id] = updated
            updated
        } else {
            val created = WorkspaceFileRow(id, workspaceId, path, s3Key, contentHash)
            store[id] = created
            created
        }
    }

    override fun findByPath(workspaceId: UUID, path: String): WorkspaceFileRow? =
        store.values.firstOrNull { it.workspaceId == workspaceId && it.path == path }

    override fun findByFileId(workspaceId: UUID, fileId: UUID): WorkspaceFileRow? =
        store[fileId]?.takeIf { it.workspaceId == workspaceId }

    override fun listByWorkspace(workspaceId: UUID): List<WorkspaceFileRow> =
        store.values.filter { it.workspaceId == workspaceId }

    override fun deleteByFileId(workspaceId: UUID, fileId: UUID): Boolean {
        val existing = store[fileId] ?: return false
        if (existing.workspaceId != workspaceId) return false
        store.remove(fileId)
        return true
    }
}

internal class InMemoryNoteRepository(
    private val workspaces: WorkspaceRepository,
) : NoteRepository {
    private val store = mutableMapOf<UUID, NoteRow>()

    override fun register(workspaceId: UUID, path: String): NoteRow {
        val existing = store.values.firstOrNull { it.workspaceId == workspaceId && it.path == path }
        if (existing != null) {
            val restored = existing.copy(deletedAt = null)
            store[existing.id] = restored
            return restored
        }
        val row = NoteRow(UUID.randomUUID(), workspaceId, path, null)
        store[row.id] = row
        return row
    }

    override fun softDelete(noteId: UUID) {
        val existing = store[noteId] ?: return
        store[noteId] = existing.copy(deletedAt = OffsetDateTime.now(ZoneOffset.UTC))
    }

    override fun listByWorkspace(workspaceId: UUID): List<NoteRow> =
        store.values.filter { it.workspaceId == workspaceId }

    override fun findById(noteId: UUID): NoteRow? = store[noteId]

    override fun assertAccess(noteId: UUID, userId: UUID): NoteRow {
        val note = store[noteId] ?: throw NotFoundException("Note not found")
        if (!workspaces.isMember(note.workspaceId, userId)) throw AccessDeniedException()
        return note
    }
}

internal class InMemoryNoteKeyRepository : NoteKeyRepository {
    private val store = mutableMapOf<Pair<UUID, UUID>, ByteArray>()

    override fun upsert(noteId: UUID, userId: UUID, encryptedKey: ByteArray) {
        store[noteId to userId] = encryptedKey
    }

    override fun findKey(noteId: UUID, userId: UUID): ByteArray? = store[noteId to userId]
}

internal class InMemoryNoteUpdateRepository : NoteUpdateRepository {
    private val store = mutableListOf<NoteUpdateRow>()

    override fun push(noteId: UUID, deviceId: String, nonce: ByteArray, ciphertext: ByteArray): Long {
        val nextSeq = (store.filter { it.noteId == noteId }.maxOfOrNull { it.seq } ?: 0L) + 1L
        store += NoteUpdateRow(UUID.randomUUID(), noteId, deviceId, nextSeq, nonce, ciphertext)
        return nextSeq
    }

    override fun listSince(noteId: UUID, sinceSeq: Long, limit: Int): List<NoteUpdateRow> =
        store.filter { it.noteId == noteId && it.seq > sinceSeq }
            .sortedBy { it.seq }
            .take(limit)
}

internal class InMemoryNoteSnapshotRepository : NoteSnapshotRepository {
    private val store = mutableMapOf<UUID, NoteSnapshotRow>()

    override fun createWithId(id: UUID, noteId: UUID, s3Key: String) {
        store[id] = NoteSnapshotRow(id, noteId, s3Key, seqUpTo = 0L, confirmedAt = null)
    }

    override fun confirm(noteId: UUID, snapshotId: UUID, seqUpTo: Long): Boolean {
        val row = store[snapshotId] ?: return false
        if (row.noteId != noteId) return false
        store[snapshotId] = row.copy(seqUpTo = seqUpTo, confirmedAt = OffsetDateTime.now(ZoneOffset.UTC))
        return true
    }

    override fun findLatest(noteId: UUID): NoteSnapshotRow? =
        store.values
            .filter { it.noteId == noteId && it.confirmedAt != null }
            .maxWithOrNull(compareBy<NoteSnapshotRow> { it.seqUpTo }.thenBy { it.confirmedAt })

    override fun findById(snapshotId: UUID): NoteSnapshotRow? = store[snapshotId]

    override fun deleteOlderSnapshots(noteId: UUID, keepSnapshotId: UUID): List<String> {
        val obsolete = store.values.filter { it.noteId == noteId && it.id != keepSnapshotId }
        obsolete.forEach { store.remove(it.id) }
        return obsolete.map { it.s3Key }
    }
}
