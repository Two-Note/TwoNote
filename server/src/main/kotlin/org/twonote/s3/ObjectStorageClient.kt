package org.twonote.s3

/**
 * Abstraction for generating presigned object-storage URLs for encrypted
 * CRDT snapshots and binary workspace files.
 */
interface ObjectStorageClient {
    /** Generates a time-limited presigned PUT URL for uploading [key]. */
    suspend fun presignedPutUrl(key: String, expirySeconds: Int = 900): String

    /** Generates a time-limited presigned GET URL for downloading [key]. */
    suspend fun presignedGetUrl(key: String, expirySeconds: Int = 900): String

    /** Deletes [key] from object storage. */
    suspend fun deleteObject(key: String)
}
