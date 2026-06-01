package org.twonote.plugins.settings

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.twonote.api.CapabilityVisibility
import org.twonote.api.SecretsCrypto
import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteRequest
import org.twonote.api.models.SecretRequest
import org.twonote.api.models.SecretWrite
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest

/**
 * Registers auto-namespaced secrets capabilities (secrets.get / secrets.set / secrets.delete)
 * that are encrypted with AES-256-GCM at rest.
 *
 * Key management is automatic:
 * 1. On first access, checks for an existing key at `global/secrets.key`.
 * 2. If missing, generates a new 32-byte AES key and stores it (Base64-encoded).
 * 3. Secrets are stored in `global/secrets.dat` as a JSON object mapping
 *    namespace → { key → Base64(IV + ciphertext) }.
 *
 * Secrets are PUBLIC capabilities (auto-namespaced). There is no cross-namespace access.
 */
internal suspend fun TwoNoteKernel.registerSecretsCapabilities() {
    val secretsFileName = "secrets.dat"
    val secretsKeyName = "secrets.key"
    var secretKey: ByteArray? = null
    var secretsCache: MutableMap<String, MutableMap<String, String>>? = null

    suspend fun createAndStoreKey(): ByteArray {
        val newKey = SecretsCrypto.generateKey()
        val encoded = newKey.toByteString().base64()
        sendRequest<Unit>(
            "org.twonote.io", "global.write", FileWriteRequest(secretsKeyName, encoded)
        )
        return newKey
    }

    suspend fun ensureSecretKey(): ByteArray {
        val cached = secretKey
        if (cached != null) return cached
        val existing = sendRequest<String>(
            "org.twonote.io", "global.read", FileOperation(secretsKeyName)
        )
        val key = if (existing.isSuccess) {
            val decoded = existing.getOrThrow().decodeBase64()
            if (decoded != null && decoded.size == 32) decoded.toByteArray()
            else createAndStoreKey()
        } else {
            createAndStoreKey()
        }
        secretKey = key
        return key
    }

    suspend fun encodeSecretsValue(value: Any?, key: ByteArray): String {
        val plaintext = value.toJsonElement().toString().encodeToByteArray()
        val encrypted = SecretsCrypto.encrypt(plaintext, key)
        return encrypted.toByteString().base64()
    }

    suspend fun decodeSecretsValue(encoded: String, key: ByteArray): Any? {
        val encrypted = encoded.decodeBase64()?.toByteArray()
            ?: throw IllegalStateException("Invalid Base64 in secrets file")
        val plaintext = SecretsCrypto.decrypt(encrypted, key)
        val jsonStr = plaintext.decodeToString()
        val element = settingsJson.parseToJsonElement(jsonStr)
        return element.toAny()
    }

    suspend fun loadSecrets(): MutableMap<String, MutableMap<String, String>> {
        if (secretsCache != null) return secretsCache!!
        val result = sendRequest<String>(
            "org.twonote.io", "global.read", FileOperation(secretsFileName)
        )
        secretsCache = if (result.isSuccess) {
            val content = result.getOrThrow()
            if (content.isNotBlank()) {
                val root = settingsJson.parseToJsonElement(content).jsonObject
                val map = mutableMapOf<String, MutableMap<String, String>>()
                for (entry in root.entries) {
                    val nsObj = entry.value as JsonObject
                    val entries = mutableMapOf<String, String>()
                    for (pair in nsObj.entries) {
                        entries[pair.key] = (pair.value as JsonPrimitive).content
                    }
                    map[entry.key] = entries
                }
                map
            } else mutableMapOf()
        } else mutableMapOf()

        return secretsCache
    }

    suspend fun saveSecrets(data: Map<String, Map<String, String>>) {
        val clean = data.filterValues { it.isNotEmpty() }
        val content = buildJsonObject {
            clean.forEach { (ns, entries) ->
                put(ns, buildJsonObject {
                    entries.forEach { (key, value) -> put(key, JsonPrimitive(value)) }
                })
            }
        }.toString()
        sendRequest<Unit>(
            "org.twonote.io", "global.write", FileWriteRequest(secretsFileName, content)
        )
    }

    registerCapability<SecretRequest, Any?>("secrets.get", CapabilityVisibility.PUBLIC) { req ->
        val key = ensureSecretKey()
        val data = loadSecrets()
        val encrypted = data[callerNamespace]?.get(req.key) ?: return@registerCapability null
        try {
            decodeSecretsValue(encrypted, key)
        } catch (_: Exception) {
            null
        }
    }

    registerCapability<SecretWrite, Unit>("secrets.set", CapabilityVisibility.PUBLIC) { req ->
        val key = ensureSecretKey()
        val data = loadSecrets()
        val encrypted = encodeSecretsValue(req.value, key)
        data.getOrPut(callerNamespace) { mutableMapOf() }[req.key] = encrypted
        saveSecrets(data)
    }

    registerCapability<SecretRequest, Unit>("secrets.delete", CapabilityVisibility.PUBLIC) { req ->
        ensureSecretKey()
        val data = loadSecrets()
        data[callerNamespace]?.remove(req.key)
        saveSecrets(data)
    }
}
