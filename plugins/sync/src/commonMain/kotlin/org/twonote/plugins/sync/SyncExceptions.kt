package org.twonote.plugins.sync

/**
 * Signals that the server returned HTTP 403 on a workspace or note operation,
 * indicating that stored workspace/note IDs belong to a different user.
 */
internal class WorkspaceAccessException : Exception(
    "Server returned 403 — stored workspace state belongs to a different user"
)

/**
 * Thrown when the server has no key for a note that already has encrypted updates.
 * Generating a new key would overwrite the real key and break decryption on all devices,
 * so the note is deferred until the registering device finishes uploading its key.
 */
internal class NoteKeyUnavailableException(noteId: String, updateCount: Int) : Exception(
    "No key on server for $noteId but $updateCount update(s) exist — deferring until key is available"
)
