package org.twonote.plugins.sync

import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.logD
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.logW
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteBytesRequest

/**
 * Discovers local note files and reconciles the local [NoteIndex] with the
 * authoritative server note listing.
 */
internal class NoteDiscoveryService(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
    private val noteIndex: NoteIndex,
) {
    /**
     * Lists all note files in the workspace.
     *
     * Returns `null` when the workspace directory does not exist (no workspace opened yet)
     * so callers do not misinterpret a missing directory as mass deletion.
     */
    suspend fun discoverWorkspaceNotes(): Set<String>? {
        return try {
            val paths = kernel.sendRequest<List<String>>(
                targetNamespace = "org.twonote.io",
                action = "workspace.listRecursive",
                payload = FileOperation("."),
            ).getOrThrow()
            paths.filter { isNoteFile(it) }.toSet()
        } catch (e: Exception) {
            kernel.logD("NoteDiscoveryService: workspace directory not found or error — ${e.message}")
            null
        }
    }

    /**
     * Fetches the server note list and:
     * - Creates 0-byte stubs + registers unknown non-deleted notes in [noteIndex].
     * - Deletes local files + clears state for notes marked deleted or absent on server.
     *
     * @throws WorkspaceAccessException if the server returns HTTP 403.
     */
    suspend fun discoverServerNotes(
        workspaceId: String,
        api: SyncApi,
        onEvictDocument: (noteId: String) -> Unit,
    ) {
        try {
            val serverNotes = api.listNotes(workspaceId)
            var newCount = 0
            var deletedCount = 0

            for (note in serverNotes) {
                if (note.deleted) {
                    val hadEntry = noteIndex.noteIdForPath(note.path) != null
                    if (hadEntry) {
                        removeLocalNote(note.path, note.noteId, onEvictDocument)
                        deletedCount++
                        kernel.logI("NoteDiscoveryService: ${note.path} deleted on server, removed locally")
                    }
                } else if (noteIndex.noteIdForPath(note.path) == null) {
                    try {
                        kernel.sendRequest<Unit>(
                            targetNamespace = "org.twonote.io",
                            action = "workspace.writeBytes",
                            payload = FileWriteBytesRequest(note.path, ByteArray(0)),
                        ).getOrThrow()
                        noteIndex.put(note.path, note.noteId)
                        newCount++
                        kernel.logI("NoteDiscoveryService: registered ${note.path} → ${note.noteId}")
                    } catch (e: Exception) {
                        kernel.logW("NoteDiscoveryService: skipping ${note.path} — could not create stub: ${e.message}")
                    }
                }
            }

            // Secondary removal: server listing is authoritative; remove any local index
            // entries absent from the server response.
            val serverPaths = serverNotes.map { it.path }.toSet()
            for (path in noteIndex.allPaths()) {
                if (path !in serverPaths) {
                    val noteId = noteIndex.noteIdForPath(path) ?: continue
                    removeLocalNote(path, noteId, onEvictDocument)
                    deletedCount++
                    kernel.logI("NoteDiscoveryService: $path absent from server listing, removing locally")
                }
            }

            if (newCount > 0) kernel.logI("NoteDiscoveryService: registered $newCount new note(s) from server")
            if (deletedCount > 0) kernel.logI("NoteDiscoveryService: propagated $deletedCount deletion(s) from server")
            if (newCount == 0 && deletedCount == 0) kernel.logD("NoteDiscoveryService: no changes from server")
        } catch (e: SyncApiException) {
            if (e.statusCode == 403) {
                kernel.logW("NoteDiscoveryService: 403 — workspace belongs to a different user")
                throw WorkspaceAccessException()
            }
            kernel.logW("NoteDiscoveryService: failed — ${e::class.simpleName}: ${e.message}")
        } catch (e: Exception) {
            // WasmJS: typed catch for SyncApiException can fall through in coroutines.
            val apiEx = e as? SyncApiException
            if (apiEx?.statusCode == 403) {
                kernel.logW("NoteDiscoveryService: 403 — workspace belongs to a different user")
                throw WorkspaceAccessException()
            }
            kernel.logW("NoteDiscoveryService: failed — ${e::class.simpleName}: ${e.message}")
        }
    }

    private suspend fun removeLocalNote(
        path: String,
        noteId: String,
        onEvictDocument: (noteId: String) -> Unit,
    ) {
        noteIndex.removeByPath(path)
        onEvictDocument(noteId)
        stateStore.clearNoteState(noteId)
        try {
            kernel.sendRequest<Unit>(
                targetNamespace = "org.twonote.io",
                action = "workspace.delete",
                payload = FileOperation(path),
            ).getOrThrow()
        } catch (_: Exception) {
            // File already gone — fine.
        }
    }
}
