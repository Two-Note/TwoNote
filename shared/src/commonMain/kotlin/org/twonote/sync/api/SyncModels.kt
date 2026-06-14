package org.twonote.sync.api

import kotlinx.serialization.Serializable

// ── User Keys ─────────────────────────────────────────────────────────────────

@Serializable
data class UploadKeysRequest(
    val publicKey: String,                   // base64
    val encryptedPrivateKey: String,         // base64
    val kdfSalt: String,                     // base64
    val kdfIterations: Int,
    val recoveryEncryptedPrivateKey: String, // base64
    val recoveryKdfSalt: String              // base64
)

@Serializable
data class UserKeysResponse(
    val publicKey: String,
    val encryptedPrivateKey: String,
    val kdfSalt: String,
    val kdfIterations: Int,
    val recoveryEncryptedPrivateKey: String,
    val recoveryKdfSalt: String
)

@Serializable
data class PublicKeyResponse(val publicKey: String)

// ── Workspaces ────────────────────────────────────────────────────────────────

@Serializable
data class CreateWorkspaceRequest(val name: String)

@Serializable
data class WorkspaceResponse(val id: String, val name: String)

// ── Notes ─────────────────────────────────────────────────────────────────────

@Serializable
data class RegisterNoteRequest(val path: String)

@Serializable
data class RegisterNoteResponse(val noteId: String)

@Serializable
data class NoteListItem(val noteId: String, val path: String, val deleted: Boolean = false)

// ── Note Keys ─────────────────────────────────────────────────────────────────

@Serializable
data class NoteKeyRequest(val encryptedKey: String) // base64

@Serializable
data class NoteKeyResponse(val encryptedKey: String)

@Serializable
data class ShareNoteRequest(
    val targetUserId: String,
    val encryptedKeyForTarget: String // base64
)

// ── CRDT Updates ──────────────────────────────────────────────────────────────

@Serializable
data class PushUpdateRequest(
    val deviceId: String,
    val nonce: String,      // base64
    val ciphertext: String  // base64
)

@Serializable
data class PushUpdateResponse(val seq: Long)

@Serializable
data class NoteUpdateDto(
    val id: String,
    val seq: Long,
    val deviceId: String,
    val nonce: String,      // base64
    val ciphertext: String  // base64
)

// ── Snapshots ─────────────────────────────────────────────────────────────────

@Serializable
data class SnapshotResponse(
    val s3Key: String,
    val seqUpTo: Long,
    val presignedGetUrl: String
)

@Serializable
data class PrepareSnapshotResponse(
    val snapshotId: String,
    val presignedPutUrl: String
)

@Serializable
data class ConfirmSnapshotRequest(
    val snapshotId: String,
    val seqUpTo: Long
)

// ── Workspace Keys ────────────────────────────────────────────────────────────

@Serializable
data class WorkspaceKeyRequest(val encryptedKey: String) // base64

@Serializable
data class WorkspaceKeyResponse(val encryptedKey: String)

// ── Workspace Files ───────────────────────────────────────────────────────────

/** Single item returned by GET /workspaces/{id}/files */
@Serializable
data class WorkspaceFileItem(
    val fileId: String,
    val path: String,
    val contentHash: String? = null,
    val presignedGetUrl: String,
)

/** Response from POST /workspaces/{id}/files/prepare */
@Serializable
data class PrepareWorkspaceFileResponse(
    val fileId: String,
    val presignedPutUrl: String,
)
