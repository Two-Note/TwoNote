package org.twonote.api

actual object SecretsCrypto {
    actual fun generateKey(): ByteArray = throw UnsupportedOperationException("Secrets not supported on Wasm")
    actual fun encrypt(plaintext: ByteArray, key: ByteArray): ByteArray = throw UnsupportedOperationException("Secrets not supported on Wasm")
    actual fun decrypt(ciphertext: ByteArray, key: ByteArray): ByteArray = throw UnsupportedOperationException("Secrets not supported on Wasm")
}
