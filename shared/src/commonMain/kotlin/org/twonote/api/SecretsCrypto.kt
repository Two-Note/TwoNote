package org.twonote.api

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES

/**
 * AES-256-GCM encryption for secrets storage, backed by
 * [dev.whyoleg.cryptography] with the optimal provider for each platform
 * (JCA on JVM/Android, WebCrypto on JS/Wasm, CryptoKit on Apple).
 *
 * The encrypted output format is: **IV (12 bytes) || ciphertext || GCM tag (16 bytes)**,
 * as produced and consumed by the library's `AuthenticatedCipher`.
 */
object SecretsCrypto {
    private val algorithm = CryptographyProvider.Default.get(AES.GCM)

    /**
     * Generates a cryptographically random 256-bit (32-byte) AES key.
     */
    suspend fun generateKey(): ByteArray {
        return algorithm
            .keyGenerator(AES.Key.Size.B256)
            .generateKey()
            .encodeToByteArray(AES.Key.Format.RAW)
    }

    /**
     * Encrypts [plaintext] with AES-256-GCM using the given [key].
     *
     * @return IV (12 bytes) concatenated with the ciphertext (which includes the GCM tag).
     */
    suspend fun encrypt(plaintext: ByteArray, key: ByteArray): ByteArray {
        val aesKey = algorithm
            .keyDecoder()
            .decodeFromByteArray(AES.Key.Format.RAW, key)
        return aesKey.cipher().encrypt(plaintext)
    }

    /**
     * Decrypts a value produced by [encrypt].
     *
     * @param ciphertext IV (12 bytes) concatenated with ciphertext (including GCM tag).
     * @param key The 32-byte AES key used during encryption.
     * @return The original plaintext bytes.
     * @throws Exception if the key is wrong or the data is corrupted (GCM auth fails).
     */
    suspend fun decrypt(ciphertext: ByteArray, key: ByteArray): ByteArray {
        val aesKey = algorithm
            .keyDecoder()
            .decodeFromByteArray(AES.Key.Format.RAW, key)
        return aesKey.cipher().decrypt(ciphertext)
    }
}
