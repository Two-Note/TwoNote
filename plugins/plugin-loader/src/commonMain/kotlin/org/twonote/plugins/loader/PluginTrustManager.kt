package org.twonote.plugins.loader

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.EdDSA
import dev.whyoleg.cryptography.algorithms.SHA256
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.twonote.api.SecurityException
import org.twonote.api.plugin.PluginMeta
import org.twonote.wasm.WasmMetadataExtractor
import org.twonote.wasm.WasmPluginSignature
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class TrustedPluginRecord(
    val namespace: String,
    val signerPublicKeyBase64: String,
    val grantedCapabilities: List<String>,
    val sha256Hex: String,
    val enabled: Boolean = true,
)

@Serializable
data class TrustStoreSnapshot(
    val records: Map<String, TrustedPluginRecord> = emptyMap(),
)

sealed interface TrustVerificationResult {
    data class Trusted(val record: TrustedPluginRecord?) : TrustVerificationResult
    data class ApprovalRequired(
        val metadata: PluginMeta,
        val signature: WasmPluginSignature,
        val sha256Hex: String,
    ) : TrustVerificationResult
}

/**
 * Verifies Ed25519 signatures and enforces Trust-on-First-Use (TOFU) with signer pinning
 * for dynamically loaded Wasm plugins.
 */
@OptIn(ExperimentalEncodingApi::class)
class PluginTrustManager(
    private val allowUnsignedInDev: Boolean = false,
    private val autoApproveTrusted: Boolean = false,
    private val loadStore: suspend () -> TrustStoreSnapshot = { TrustStoreSnapshot() },
    private val saveStore: suspend (TrustStoreSnapshot) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val storeMutex = Mutex()
    private var cachedStore: TrustStoreSnapshot? = null

    private suspend fun getStoreLocked(): TrustStoreSnapshot {
        return cachedStore ?: loadStore().also { cachedStore = it }
    }

    private suspend fun updateStoreLocked(transform: (TrustStoreSnapshot) -> TrustStoreSnapshot) {
        val updated = transform(getStoreLocked())
        cachedStore = updated
        saveStore(updated)
    }

    suspend fun listTrusted(): List<TrustedPluginRecord> = storeMutex.withLock {
        getStoreLocked().records.values.toList()
    }

    suspend fun verifyForLoad(metadata: PluginMeta, wasmBytes: ByteArray): TrustVerificationResult {
        val signature = WasmMetadataExtractor.extractSignature(wasmBytes)
        if (signature == null) {
            if (allowUnsignedInDev) {
                return TrustVerificationResult.Trusted(record = null)
            }
            throw SecurityException(
                "Plugin '${metadata.namespace}' is unsigned and unsigned Wasm plugins are disabled."
            )
        }

        if (!signature.algorithm.equals("Ed25519", ignoreCase = true)) {
            throw SecurityException("Unsupported signature algorithm: ${signature.algorithm}")
        }

        val signablePayload = WasmMetadataExtractor.computeSignablePayload(wasmBytes)
        verifyEd25519Signature(signablePayload, signature)
        val sha256Hex = computeSha256Hex(signablePayload)

        return storeMutex.withLock {
            val existing = getStoreLocked().records[metadata.namespace]
            if (existing != null) {
                if (existing.signerPublicKeyBase64 != signature.publicKeyBase64) {
                    throw SecurityException(
                        "Signer mismatch for '${metadata.namespace}': expected pinned key " +
                            "${existing.signerPublicKeyBase64.take(12)}..., got ${signature.publicKeyBase64.take(12)}..."
                    )
                }
                if (!existing.enabled) {
                    throw SecurityException("Plugin '${metadata.namespace}' is disabled in the trust store.")
                }
                // Refresh hash and auto-approved capabilities if upgraded by the same trusted signer
                val ungranted = metadata.capabilities.filterNot { it in existing.grantedCapabilities }
                if (ungranted.isNotEmpty() && !autoApproveTrusted) {
                    return@withLock TrustVerificationResult.ApprovalRequired(metadata, signature, sha256Hex)
                }
                val updatedGranted = if (ungranted.isNotEmpty()) {
                    (existing.grantedCapabilities + ungranted).distinct()
                } else {
                    existing.grantedCapabilities
                }
                val resolvedRecord = if (existing.sha256Hex != sha256Hex || updatedGranted != existing.grantedCapabilities) {
                    val updated = existing.copy(
                        sha256Hex = sha256Hex,
                        grantedCapabilities = updatedGranted,
                    )
                    updateStoreLocked { store ->
                        store.copy(records = store.records + (metadata.namespace to updated))
                    }
                    updated
                } else {
                    existing
                }
                return@withLock TrustVerificationResult.Trusted(resolvedRecord)
            }

            if (autoApproveTrusted) {
                val record = approveLocked(metadata, signature.publicKeyBase64, sha256Hex)
                return@withLock TrustVerificationResult.Trusted(record)
            }

            TrustVerificationResult.ApprovalRequired(metadata, signature, sha256Hex)
        }
    }

    private suspend fun approveLocked(
        metadata: PluginMeta,
        signerPublicKeyBase64: String,
        sha256Hex: String,
    ): TrustedPluginRecord {
        val record = TrustedPluginRecord(
            namespace = metadata.namespace,
            signerPublicKeyBase64 = signerPublicKeyBase64,
            grantedCapabilities = metadata.capabilities.toList(),
            sha256Hex = sha256Hex,
            enabled = true,
        )
        updateStoreLocked { store ->
            store.copy(records = store.records + (metadata.namespace to record))
        }
        return record
    }

    suspend fun approve(
        metadata: PluginMeta,
        signerPublicKeyBase64: String,
        sha256Hex: String,
    ): TrustedPluginRecord = storeMutex.withLock {
        approveLocked(metadata, signerPublicKeyBase64, sha256Hex)
    }

    suspend fun revoke(namespace: String): Boolean = storeMutex.withLock {
        val existed = getStoreLocked().records.containsKey(namespace)
        if (existed) {
            updateStoreLocked { store -> store.copy(records = store.records - namespace) }
        }
        existed
    }

    suspend fun setEnabled(namespace: String, enabled: Boolean): Boolean = storeMutex.withLock {
        val existing = getStoreLocked().records[namespace] ?: return@withLock false
        updateStoreLocked { store ->
            store.copy(records = store.records + (namespace to existing.copy(enabled = enabled)))
        }
        true
    }

    fun encodeStore(snapshot: TrustStoreSnapshot): String = json.encodeToString(TrustStoreSnapshot.serializer(), snapshot)

    fun decodeStore(raw: String): TrustStoreSnapshot = json.decodeFromString(TrustStoreSnapshot.serializer(), raw)

    private suspend fun verifyEd25519Signature(payload: ByteArray, signature: WasmPluginSignature) {
        val provider = CryptographyProvider.Default
        val eddsa = provider.get(EdDSA)
        val pubBytes = Base64.decode(signature.publicKeyBase64)
        val sigBytes = Base64.decode(signature.signatureBase64)
        val publicKey = eddsa.publicKeyDecoder(EdDSA.Curve.Ed25519)
            .decodeFromByteArray(EdDSA.PublicKey.Format.RAW, pubBytes)
        val valid = publicKey.signatureVerifier().tryVerifySignature(payload, sigBytes)
        if (!valid) {
            throw SecurityException("Invalid Ed25519 signature for Wasm plugin")
        }
    }

    private suspend fun computeSha256Hex(payload: ByteArray): String {
        val digest = CryptographyProvider.Default.get(SHA256).hasher().hash(payload)
        return digest.joinToString("") { byte ->
            val v = byte.toInt() and 0xFF
            val hex = v.toString(16)
            if (hex.length == 1) "0$hex" else hex
        }
    }
}
