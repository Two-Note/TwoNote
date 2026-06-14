package org.twonote.plugins.sync.crypto

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.PBKDF2
import dev.whyoleg.cryptography.algorithms.RSA
import dev.whyoleg.cryptography.algorithms.SHA256
import dev.whyoleg.cryptography.algorithms.SHA512
import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.BinarySize.Companion.bytes

/**
 * End-to-end encryption helpers for the TwoNote sync vault.
 *
 * Key hierarchy:
 * ```
 * passphrase ──PBKDF2──► wrapping key (AES-256-GCM) ──► encrypted private key
 * RSA-OAEP 2048-bit key pair — public key stored on server
 * per-note AES-256-GCM key — encrypted with owner's RSA public key and stored in note_keys
 * ```
 *
 * Wire format for AES-GCM ciphertext: the library prepends the random IV automatically.
 * All byte arrays are raw; callers base64-encode for transport / storage.
 */
object SyncCrypto {

    private val provider = CryptographyProvider.Default
    private val aesCipher = provider.get(AES.GCM)
    private val rsaOaep   = provider.get(RSA.OAEP)
    private val pbkdf2    = provider.get(PBKDF2)

    // ── AES-256-GCM ─────────────────────────────────────────────────────────

    /**
     * Generate a random 256-bit AES-GCM note encryption key.
     * Returns the raw key bytes (32 bytes).
     */
    suspend fun generateNoteKey(): ByteArray {
        val key = aesCipher.keyGenerator(AES.Key.Size.B256).generateKey()
        return key.encodeToByteArray(AES.Key.Format.RAW)
    }

    /**
     * Encrypt [plaintext] with [rawAesKey].
     * The library prepends the random IV; the returned bytes are self-contained.
     */
    suspend fun encryptNote(rawAesKey: ByteArray, plaintext: ByteArray): ByteArray {
        val key    = aesCipher.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, rawAesKey)
        val cipher = key.cipher()
        return cipher.encrypt(plaintext)
    }

    /**
     * Decrypt [ciphertext] (as returned by [encryptNote]) with [rawAesKey].
     */
    suspend fun decryptNote(rawAesKey: ByteArray, ciphertext: ByteArray): ByteArray {
        val key    = aesCipher.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, rawAesKey)
        val cipher = key.cipher()
        return cipher.decrypt(ciphertext)
    }

    // ── RSA-OAEP 2048 ────────────────────────────────────────────────────────

    /**
     * Generate a 2048-bit RSA-OAEP key pair.
     * Returns (publicKeyDer, privateKeyDer).
     */
    suspend fun generateKeyPair(): Pair<ByteArray, ByteArray> {
        val keyPair = rsaOaep.keyPairGenerator(2048.bits, SHA256).generateKey()
        val pub  = keyPair.publicKey.encodeToByteArray(RSA.PublicKey.Format.DER)
        val priv = keyPair.privateKey.encodeToByteArray(RSA.PrivateKey.Format.DER)
        return pub to priv
    }

    /**
     * Wrap (encrypt) [rawNoteKey] with [recipientPublicKeyDer] via RSA-OAEP.
     * Used when registering or sharing a note.
     */
    suspend fun encryptNoteKey(
        rawNoteKey: ByteArray,
        recipientPublicKeyDer: ByteArray,
    ): ByteArray {
        val pubKey    = rsaOaep.publicKeyDecoder(SHA256).decodeFromByteArray(RSA.PublicKey.Format.DER, recipientPublicKeyDer)
        return pubKey.encryptor().encrypt(rawNoteKey)
    }

    /**
     * Unwrap an RSA-OAEP-wrapped note key with [privateKeyDer].
     */
    suspend fun decryptNoteKey(
        encryptedNoteKey: ByteArray,
        privateKeyDer: ByteArray,
    ): ByteArray {
        val privKey   = rsaOaep.privateKeyDecoder(SHA256).decodeFromByteArray(RSA.PrivateKey.Format.DER, privateKeyDer)
        return privKey.decryptor().decrypt(encryptedNoteKey)
    }

    // ── SHA-256 hashing ──────────────────────────────────────────────────────

    private val sha256 = provider.get(SHA256)

    /**
     * Compute the SHA-256 digest of [data] and return it as a lowercase hex string.
     * Used for content-hash comparisons in workspace file sync.
     */
    suspend fun sha256Hex(data: ByteArray): String {
        val digest = sha256.hasher().hash(data)
        return buildString(digest.size * 2) {
            for (b in digest) {
                val i = b.toInt() and 0xFF
                append("0123456789abcdef"[i ushr 4])
                append("0123456789abcdef"[i and 0x0F])
            }
        }
    }

    /**
     * Derive an AES-256-GCM wrapping key from a passphrase + salt using PBKDF2-HMAC-SHA512.
     *
     * @param passphrase  UTF-8 passphrase bytes.
     * @param salt        Random 16-byte salt — store alongside the wrapped private key.
     * @param iterations  PBKDF2 iteration count (default 200 000).
     * @return 32 raw wrapping-key bytes.
     */
    suspend fun deriveWrappingKey(
        passphrase: ByteArray,
        salt: ByteArray,
        iterations: Int = 600_000,
    ): ByteArray =
        pbkdf2.secretDerivation(
            digest     = SHA512,
            iterations = iterations,
            outputSize = 32.bytes,
            salt       = salt,
        ).deriveSecretToByteArray(passphrase)

    /**
     * Wrap (encrypt) [privateKeyDer] with [wrappingKeyBytes] (AES-256-GCM).
     * Returns the ciphertext bytes that include the IV.
     */
    suspend fun wrapPrivateKey(
        privateKeyDer: ByteArray,
        wrappingKeyBytes: ByteArray,
    ): ByteArray = encryptNote(wrappingKeyBytes, privateKeyDer)

    /**
     * Unwrap (decrypt) a private key previously wrapped with [wrapPrivateKey].
     */
    suspend fun unwrapPrivateKey(
        wrappedPrivateKey: ByteArray,
        wrappingKeyBytes: ByteArray,
    ): ByteArray = decryptNote(wrappingKeyBytes, wrappedPrivateKey)
}
