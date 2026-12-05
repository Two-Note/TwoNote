package org.twonote.plugins.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.getSecret
import org.twonote.api.extensions.setSecret

private val json = Json { ignoreUnknownKeys = true }

/**
 * Persistent mapping of server-assigned `noteId` to the local file path.
 *
 * Stored as a JSON blob under a single kernel secret key so the sync engine
 * can look up a noteId by path (and vice versa) without hitting the network.
 * All read-modify-write operations are serialized via [mutex].
 */
class NoteIndex(private val kernel: TwoNoteKernel) {

    private val mutex = Mutex()

    @Serializable
    private data class NoteIndexData(
        val byPath:   Map<String, String> = emptyMap(), // path → noteId
        val byNoteId: Map<String, String> = emptyMap(), // noteId → path
    )

    private suspend fun load(): NoteIndexData {
        val raw = kernel.getSecret<String>(SECRET_KEY).getOrNull() ?: return NoteIndexData()
        return try { json.decodeFromString(raw) } catch (_: Exception) { NoteIndexData() }
    }

    private suspend fun save(data: NoteIndexData) {
        kernel.setSecret(SECRET_KEY, json.encodeToString(data))
    }

    /** Register a new path → noteId mapping (or overwrite existing). */
    suspend fun put(path: String, noteId: String) = mutex.withLock {
        val data = load()
        save(data.copy(
            byPath   = data.byPath   + (path   to noteId),
            byNoteId = data.byNoteId + (noteId to path),
        ))
    }

    /** Remove a note by path (e.g. after local deletion). */
    suspend fun removeByPath(path: String) = mutex.withLock {
        val data   = load()
        val noteId = data.byPath[path] ?: return@withLock
        save(data.copy(
            byPath   = data.byPath   - path,
            byNoteId = data.byNoteId - noteId,
        ))
    }

    /** Look up the server `noteId` for a local file path. Returns null if unknown. */
    suspend fun noteIdForPath(path: String): String? = mutex.withLock { load().byPath[path] }

    /** Look up the local path for a server `noteId`. Returns null if unknown. */
    suspend fun pathForNoteId(noteId: String): String? = mutex.withLock { load().byNoteId[noteId] }

    /** All known paths (keys registered via [put]). */
    suspend fun allPaths(): Set<String> = mutex.withLock { load().byPath.keys }

    /** Remove all entries (e.g. when a different user's token is detected). */
    suspend fun clear() = mutex.withLock {
        save(NoteIndexData())
    }

    companion object {
        private const val SECRET_KEY = "sync_note_index"
    }
}
