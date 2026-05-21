package org.twonote.api

/**
 * Platform-specific AES-256-GCM encryption for secrets storage.
 *
 * Each platform provides an `actual` implementation:
 * - **JVM / Android**: Uses `javax.crypto.Cipher` with AES/GCM/NoPadding.
 * - **JS / Wasm**: Throws [UnsupportedOperationException] (not yet supported).
 *
 * The encrypted output format is: **IV (12 bytes) || ciphertext**,
 * where the ciphertext includes the GCM authentication tag.
 */
expect object SecretsCrypto {

    /**
     * Generates a cryptographically random 256-bit (32-byte) AES key.
     */
    fun generateKey(): ByteArray

    /**
     * Encrypts [plaintext] with AES-256-GCM using the given [key].
     *
     * @return IV (12 bytes) concatenated with the ciphertext.
     */
    fun encrypt(plaintext: ByteArray, key: ByteArray): ByteArray

    /**
     * Decrypts a value produced by [encrypt].
     *
     * @param ciphertext IV (12 bytes) concatenated with ciphertext.
     * @param key The 32-byte AES key used during encryption.
     * @return The original plaintext bytes.
     * @throws Exception if the key is wrong or the data is corrupted (GCM auth fails).
     */
    fun decrypt(ciphertext: ByteArray, key: ByteArray): ByteArray
}
