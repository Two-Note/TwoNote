package org.twonote.plugins.sync

import kotlinx.coroutines.CancellationException
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.logD
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.logW

/**
 * Handles one-time local sync migrations and workspace discovery/adoption.
 */
internal class WorkspaceBootstrap(
    private val kernel: TwoNoteKernel,
    private val stateStore: StateStore,
    private val noteIndex: NoteIndex,
) {
    private var workspaceConfirmed = false

    /**
     * Migration v1 — clear corrupted per-note CRDT states from pre-fix bugs.
     */
    suspend fun runMigrations(onClearDoc: (noteId: String) -> Unit) {
        val currentVersion = 1
        val stored = stateStore.loadMigrationVersion()
        if (stored >= currentVersion) return

        kernel.logI("WorkspaceBootstrap: running migration v1 — clearing corrupted note CRDT states")
        for (path in noteIndex.allPaths()) {
            val noteId = noteIndex.noteIdForPath(path) ?: continue
            stateStore.clearNoteDocState(noteId)
            onClearDoc(noteId)
            kernel.logD("WorkspaceBootstrap: cleared doc state for $path ($noteId)")
        }
        stateStore.saveMigrationVersion(currentVersion)
        kernel.logI("WorkspaceBootstrap: migration v1 complete")
    }

    /**
     * Ensures a valid server workspace ID is stored in [stateStore], adopting an
     * existing workspace (preferring the one with the most notes) or creating one.
     */
    suspend fun ensureWorkspace(api: SyncApi): String? {
        if (workspaceConfirmed) {
            val existing = stateStore.loadWorkspaceId()
            if (existing != null) {
                kernel.logD("WorkspaceBootstrap: workspace already confirmed ($existing)")
                return existing
            }
            kernel.logW("WorkspaceBootstrap: workspaceConfirmed=true but stored workspaceId is gone — re-confirming")
            workspaceConfirmed = false
        }

        return try {
            val serverWorkspaces = api.listWorkspaces()
            val stored = stateStore.loadWorkspaceId()

            if (stored != null) {
                if (serverWorkspaces.any { it.id == stored }) {
                    if (serverWorkspaces.size > 1 && noteIndex.allPaths().isEmpty()) {
                        val richer = serverWorkspaces
                            .filter { it.id != stored }
                            .firstOrNull { ws ->
                                try { api.listNotes(ws.id).isNotEmpty() } catch (_: Exception) { false }
                            }
                        if (richer != null) {
                            kernel.logI("WorkspaceBootstrap: workspace $stored is empty, switching to ${richer.id}")
                            stateStore.saveWorkspaceId(richer.id)
                            workspaceConfirmed = true
                            return richer.id
                        }
                    }
                    kernel.logD("WorkspaceBootstrap: confirmed workspaceId=$stored")
                    workspaceConfirmed = true
                    return stored
                }
                kernel.logW("WorkspaceBootstrap: stored workspaceId=$stored not found on server — re-adopting")
                stateStore.saveWorkspaceId(null)
            }

            if (serverWorkspaces.isNotEmpty()) {
                val ws = serverWorkspaces
                    .maxByOrNull { ws -> try { api.listNotes(ws.id).size } catch (_: Exception) { 0 } }
                    ?: serverWorkspaces.first()
                stateStore.saveWorkspaceId(ws.id)
                kernel.logI("WorkspaceBootstrap: adopted existing workspace id=${ws.id} name='${ws.name}'")
                workspaceConfirmed = true
                return ws.id
            }

            kernel.logI("WorkspaceBootstrap: creating workspace on server")
            val ws = api.createWorkspace("My Workspace")
            stateStore.saveWorkspaceId(ws.id)
            kernel.logI("WorkspaceBootstrap: workspace created id=${ws.id}")
            workspaceConfirmed = true
            kernel.publishEvent("org.twonote.sync.workspace_created", mapOf("workspaceId" to ws.id))
            ws.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            kernel.logE("WorkspaceBootstrap: ensureWorkspace failed", e)
            null
        }
    }

    /** Clears cached workspace confirmation and local index state (e.g. on 403). */
    suspend fun resetWorkspaceState(onClearAllDocs: () -> Unit) {
        workspaceConfirmed = false
        stateStore.saveWorkspaceId(null)
        noteIndex.clear()
        onClearAllDocs()
        kernel.logW("WorkspaceBootstrap: workspace state reset — next sync will re-discover workspace")
    }

    fun resetSessionCache() {
        workspaceConfirmed = false
    }
}
