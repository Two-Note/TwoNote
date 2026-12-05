package org.twonote.repositories

/**
 * Container bundling all sync-domain repositories for dependency injection
 * across routes and tests.
 */
data class SyncRepositories(
    val users: UserRepository,
    val userKeys: UserKeyRepository,
    val workspaces: WorkspaceRepository,
    val workspaceKeys: WorkspaceKeyRepository,
    val workspaceFiles: WorkspaceFileRepository,
    val notes: NoteRepository,
    val noteKeys: NoteKeyRepository,
    val noteUpdates: NoteUpdateRepository,
    val noteSnapshots: NoteSnapshotRepository,
) {
    companion object {
        /** Creates the production Exposed/PostgreSQL repository suite. */
        fun exposed(): SyncRepositories = SyncRepositories(
            users = ExposedUserRepository(),
            userKeys = ExposedUserKeyRepository(),
            workspaces = ExposedWorkspaceRepository(),
            workspaceKeys = ExposedWorkspaceKeyRepository(),
            workspaceFiles = ExposedWorkspaceFileRepository(),
            notes = ExposedNoteRepository(),
            noteKeys = ExposedNoteKeyRepository(),
            noteUpdates = ExposedNoteUpdateRepository(),
            noteSnapshots = ExposedNoteSnapshotRepository(),
        )
    }
}
