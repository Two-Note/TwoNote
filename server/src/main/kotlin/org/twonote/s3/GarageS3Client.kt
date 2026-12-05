package org.twonote.s3

import aws.sdk.kotlin.runtime.auth.credentials.StaticCredentialsProvider
import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.presigners.presignGetObject
import aws.sdk.kotlin.services.s3.presigners.presignPutObject
import aws.sdk.kotlin.services.s3.model.DeleteObjectRequest
import aws.sdk.kotlin.services.s3.model.GetObjectRequest
import aws.sdk.kotlin.services.s3.model.PutObjectRequest
import aws.smithy.kotlin.runtime.net.url.Url
import org.twonote.config.ServerConfig
import kotlin.time.Duration.Companion.seconds

/**
 * Thin wrapper around the AWS SDK S3 client configured for Garage (or any
 * S3-compatible object store).
 *
 * ### Environment variables
 * | Variable              | Default                          |
 * |-----------------------|----------------------------------|
 * | `S3_ENDPOINT`         | `http://localhost:3900`          |
 * | `S3_EXTERNAL_ENDPOINT`| *(same as `S3_ENDPOINT`)*        |
 * | `S3_BUCKET`           | `twonote`                        |
 * | `S3_ACCESS_KEY`       | `twonote-access-key`             |
 * | `S3_SECRET_KEY`       | `twonote-secret-key`             |
 *
 * `S3_EXTERNAL_ENDPOINT` rewrites the host/port in presigned URLs before they
 * are returned to clients.  The SDK always signs against the internal
 * `S3_ENDPOINT`; the rewrite happens after signing so the signature remains
 * valid as long as the external endpoint proxies transparently to Garage.
 *
 * **Dev setup:** run `adb reverse tcp:3900 tcp:3900` and set
 * `S3_EXTERNAL_ENDPOINT=http://127.0.0.1:3900` in your `.env` so Android
 * devices can reach Garage directly.
 */
class GarageS3Client(
    config: ServerConfig.S3Config = ServerConfig.fromEnvironment().s3,
) : ObjectStorageClient {

    private val bucket           = config.bucket
    private val endpoint         = config.endpoint
    private val externalEndpoint = config.externalEndpoint
    private val accessKey        = config.accessKey
    private val secretKey        = config.secretKey

    init {
        org.slf4j.LoggerFactory.getLogger(GarageS3Client::class.java).info("endpoint={} externalEndpoint={}", endpoint, externalEndpoint)
    }

    private val client: S3Client = S3Client {
        endpointUrl       = Url.parse(endpoint)
        region            = "garage"
        forcePathStyle    = true
        credentialsProvider = StaticCredentialsProvider {
            accessKeyId     = this@GarageS3Client.accessKey
            secretAccessKey = this@GarageS3Client.secretKey
        }
    }

    override suspend fun presignedPutUrl(key: String, expirySeconds: Int): String {
        val request = PutObjectRequest { bucket = this@GarageS3Client.bucket; this.key = key }
        return client.presignPutObject(request, expirySeconds.seconds).url.toString()
            .rebaseToExternal()
    }

    override suspend fun presignedGetUrl(key: String, expirySeconds: Int): String {
        val request = GetObjectRequest { bucket = this@GarageS3Client.bucket; this.key = key }
        return client.presignGetObject(request, expirySeconds.seconds).url.toString()
            .rebaseToExternal()
    }

    override suspend fun deleteObject(key: String) {
        client.deleteObject(DeleteObjectRequest {
            bucket = this@GarageS3Client.bucket
            this.key = key
        })
    }

    /**
     * Replace the internal [endpoint] origin with [externalEndpoint] in a
     * presigned URL.  Only rewrites if they differ; returns [this] unchanged
     * when both are equal.
     */
    private fun String.rebaseToExternal(): String {
        if (endpoint == externalEndpoint) return this
        val internalOrigin = endpoint.trimEnd('/')
        val externalOrigin = externalEndpoint.trimEnd('/')
        return if (startsWith(internalOrigin)) {
            externalOrigin + substring(internalOrigin.length)
        } else {
            this
        }
    }
}
