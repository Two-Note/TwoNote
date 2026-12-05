package org.twonote.plugins.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okio.IOException
import org.twonote.api.CapabilityVisibility
import org.twonote.api.RequestContext
import org.twonote.api.Subscription
import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteBytesRequest
import org.twonote.api.models.SecretRequest
import org.twonote.api.models.SecretWrite
import org.twonote.sync.api.*
import kotlin.reflect.KClass

/**
 * In-memory [TwoNoteKernel] for sync plugin unit tests.
 * Supports `org.twonote.settings` secrets, `org.twonote.io` workspace file ops,
 * `org.twonote.editor` (`editor.getContent`), `org.twonote.system` (`log`), and events.
 */
internal class FakeSyncKernel : TwoNoteKernel {
    override val localeFlow: StateFlow<String> = MutableStateFlow("en")
    val secrets = mutableMapOf<String, Any?>()
    val files = mutableMapOf<String, ByteArray>()
    val editorBuffers = mutableMapOf<String, String>()
    val publishedEvents = mutableListOf<Pair<String, Any>>()
    var workspaceMissing: Boolean = false

    override suspend fun registerCapabilityInternal(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        handler: suspend RequestContext.(Any?) -> Any?,
    ) {}

    @Suppress("UNCHECKED_CAST")
    override suspend fun <R : Any> sendRequestInternal(
        targetNamespace: String,
        action: String,
        payload: Any,
        resultType: KClass<R>,
    ): Result<R> = when (targetNamespace to action) {
        "org.twonote.system" to "log" -> Result.success(Unit as R)

        "org.twonote.settings" to "secrets.set" -> {
            val w = payload as SecretWrite
            secrets[w.key] = w.value
            Result.success(Unit as R)
        }
        "org.twonote.settings" to "secrets.get" -> {
            val r = payload as SecretRequest
            val value = secrets[r.key]
            if (value == null) Result.failure(NoSuchElementException("Secret ${r.key} not set"))
            else Result.success(value as R)
        }
        "org.twonote.settings" to "secrets.delete" -> {
            val r = payload as SecretRequest
            secrets.remove(r.key)
            Result.success(Unit as R)
        }

        "org.twonote.io" to "workspace.listRecursive" -> {
            if (workspaceMissing) Result.failure(IOException("Workspace directory missing"))
            else Result.success(files.keys.sorted() as R)
        }
        "org.twonote.io" to "workspace.readBytes" -> {
            val op = payload as FileOperation
            val bytes = files[op.path]
            if (bytes == null) Result.failure(IOException("File not found: ${op.path}"))
            else Result.success(bytes as R)
        }
        "org.twonote.io" to "workspace.writeBytes" -> {
            val w = payload as FileWriteBytesRequest
            files[w.path] = w.content
            Result.success(Unit as R)
        }
        "org.twonote.io" to "workspace.delete" -> {
            val op = payload as FileOperation
            files.remove(op.path)
            Result.success(Unit as R)
        }

        "org.twonote.editor" to "editor.getContent" -> {
            val path = payload as String
            val buf = editorBuffers[path]
            if (buf == null) Result.failure(NoSuchElementException("Not open"))
            else Result.success(buf as R)
        }

        else -> Result.failure(UnsupportedOperationException("Unhandled capability $targetNamespace.$action"))
    }

    override fun <T : Any> publishEvent(topic: String, payload: T) {
        publishedEvents += topic to payload
    }

    override fun <T : Any> subscribe(topic: String, handler: (T) -> Unit): Subscription =
        Subscription {}
}

/**
 * In-memory [SyncApi] for sync plugin unit tests.
 */
internal class FakeSyncApi : SyncApi {
    val workspaces = mutableListOf<WorkspaceResponse>()
    val notes = mutableMapOf<String, MutableList<NoteListItem>>() // workspaceId -> items
    val noteKeys = mutableMapOf<String, String>() // noteId -> encryptedKey b64
    val updates = mutableMapOf<String, MutableList<NoteUpdateDto>>() // noteId -> updates
    val snapshots = mutableMapOf<String, SnapshotResponse>() // noteId -> latest confirmed
    val pendingSnapshots = mutableMapOf<String, Pair<String, String>>() // snapshotId -> (noteId, s3Key)
    val s3Blobs = mutableMapOf<String, ByteArray>() // url/key -> bytes
    val workspaceKeys = mutableMapOf<String, String>() // workspaceId -> encryptedKey b64
    val workspaceFiles = mutableMapOf<String, MutableMap<String, WorkspaceFileItem>>() // wsId -> (path -> item)

    var nextNoteId = 1
    var nextFileId = 1
    var nextSnapshotId = 1

    override suspend fun uploadKeys(req: UploadKeysRequest) {}
    override suspend fun getUserKeys(): UserKeysResponse = error("unused")
    override suspend fun getUserKeysOrNull(): UserKeysResponse? = null
    override suspend fun getPublicKey(userId: String): PublicKeyResponse = error("unused")

    override suspend fun listWorkspaces(): List<WorkspaceResponse> = workspaces.toList()

    override suspend fun createWorkspace(name: String): WorkspaceResponse {
        val ws = WorkspaceResponse("ws-${workspaces.size + 1}", name)
        workspaces += ws
        return ws
    }

    override suspend fun registerNote(workspaceId: String, path: String): RegisterNoteResponse {
        val list = notes.getOrPut(workspaceId) { mutableListOf() }
        val existing = list.firstOrNull { it.path == path }
        if (existing != null) {
            list.remove(existing)
            list += existing.copy(deleted = false)
            return RegisterNoteResponse(existing.noteId)
        }
        val id = "note-${nextNoteId++}"
        list += NoteListItem(id, path, deleted = false)
        return RegisterNoteResponse(id)
    }

    override suspend fun listNotes(workspaceId: String): List<NoteListItem> =
        notes[workspaceId]?.toList() ?: emptyList()

    override suspend fun deleteNote(noteId: String): Boolean {
        for ((_, list) in notes) {
            val idx = list.indexOfFirst { it.noteId == noteId }
            if (idx >= 0) {
                list[idx] = list[idx].copy(deleted = true)
                return true
            }
        }
        return false
    }

    override suspend fun uploadNoteKey(noteId: String, encryptedKey: String) {
        noteKeys[noteId] = encryptedKey
    }

    override suspend fun getNoteKey(noteId: String): NoteKeyResponse? =
        noteKeys[noteId]?.let { NoteKeyResponse(it) }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    override suspend fun pushUpdate(noteId: String, deviceId: String, ciphertext: ByteArray): PushUpdateResponse {
        val list = updates.getOrPut(noteId) { mutableListOf() }
        val seq = (list.maxOfOrNull { it.seq } ?: 0L) + 1L
        list += NoteUpdateDto(
            id = "upd-$seq",
            seq = seq,
            deviceId = deviceId,
            nonce = "",
            ciphertext = kotlin.io.encoding.Base64.encode(ciphertext),
        )
        return PushUpdateResponse(seq)
    }

    override suspend fun pullUpdates(noteId: String, afterSeq: Long, limit: Int): List<NoteUpdateDto> =
        (updates[noteId] ?: emptyList()).filter { it.seq > afterSeq }.sortedBy { it.seq }.take(limit)

    override suspend fun getLatestSnapshot(noteId: String): SnapshotResponse? = snapshots[noteId]

    override suspend fun prepareSnapshot(noteId: String): PrepareSnapshotResponse {
        val id = "snap-${nextSnapshotId++}"
        val key = "$noteId/$id.enc"
        pendingSnapshots[id] = noteId to key
        return PrepareSnapshotResponse(id, "s3://put/$key")
    }

    override suspend fun confirmSnapshot(noteId: String, snapshotId: String, seqUpTo: Long) {
        val (ownerNoteId, key) = pendingSnapshots[snapshotId] ?: error("Unknown snapshot $snapshotId")
        require(ownerNoteId == noteId)
        snapshots[noteId] = SnapshotResponse(key, seqUpTo, "s3://get/$key")
    }

    override suspend fun downloadSnapshot(presignedGetUrl: String): ByteArray =
        s3Blobs[presignedGetUrl.removePrefix("s3://get/")] ?: error("Missing snapshot blob $presignedGetUrl")

    override suspend fun uploadSnapshot(presignedPutUrl: String, bytes: ByteArray) {
        s3Blobs[presignedPutUrl.removePrefix("s3://put/")] = bytes
    }

    override suspend fun getWorkspaceKeyOrNull(workspaceId: String): WorkspaceKeyResponse? =
        workspaceKeys[workspaceId]?.let { WorkspaceKeyResponse(it) }

    override suspend fun putWorkspaceKey(workspaceId: String, encryptedKey: String) {
        workspaceKeys[workspaceId] = encryptedKey
    }

    override suspend fun listWorkspaceFiles(workspaceId: String): List<WorkspaceFileItem> =
        workspaceFiles[workspaceId]?.values?.toList() ?: emptyList()

    override suspend fun prepareWorkspaceFile(
        workspaceId: String,
        path: String,
        contentHash: String,
    ): PrepareWorkspaceFileResponse {
        val map = workspaceFiles.getOrPut(workspaceId) { mutableMapOf() }
        val existing = map[path]
        val fileId = existing?.fileId ?: "file-${nextFileId++}"
        map[path] = WorkspaceFileItem(fileId, path, contentHash, "s3://get/$workspaceId/$fileId")
        return PrepareWorkspaceFileResponse(fileId, "s3://put/$workspaceId/$fileId")
    }

    override suspend fun deleteWorkspaceFile(workspaceId: String, fileId: String) {
        val map = workspaceFiles[workspaceId] ?: return
        val key = map.entries.firstOrNull { it.value.fileId == fileId }?.key ?: return
        map.remove(key)
    }

    override suspend fun uploadWorkspaceFile(presignedPutUrl: String, bytes: ByteArray) {
        s3Blobs[presignedPutUrl.removePrefix("s3://put/")] = bytes
    }

    override suspend fun downloadWorkspaceFile(presignedGetUrl: String): ByteArray =
        s3Blobs[presignedGetUrl.removePrefix("s3://get/")] ?: error("Missing file blob $presignedGetUrl")
}
