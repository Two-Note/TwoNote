package org.twonote.wasm

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.twonote.api.plugin.PluginMeta

private val metadataJson = Json { ignoreUnknownKeys = true }

/**
 * Cryptographic signature metadata embedded in a Wasm module's `plugin_signature` custom section.
 */
@Serializable
data class WasmPluginSignature(
    val algorithm: String = "Ed25519",
    val publicKeyBase64: String,
    val signatureBase64: String,
)

/**
 * Bounds-checked parser for TwoNote custom sections in WebAssembly binaries.
 */
object WasmMetadataExtractor {

    const val METADATA_SECTION = "plugin_metadata"
    const val I18N_SECTION = "plugin_i18n"
    const val SIGNATURE_SECTION = "plugin_signature"

    private val NAMESPACE_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{1,127}$")

    fun validateNamespace(namespace: String) {
        if (namespace.contains("..") || namespace.contains('/') || namespace.contains('\\') || !NAMESPACE_REGEX.matches(namespace)) {
            throw IllegalArgumentException("Invalid plugin namespace: '$namespace'")
        }
    }

    fun extractMetadata(wasmBytes: ByteArray): PluginMeta {
        val json = parseWasmCustomSection(wasmBytes, METADATA_SECTION)?.decodeToString()
            ?: throw IllegalArgumentException("No $METADATA_SECTION custom section found in Wasm binary")

        val meta = metadataJson.decodeFromString<WasmPluginMetadata>(json).toPluginMeta()
        validateNamespace(meta.namespace)
        return meta
    }

    fun extractSignature(wasmBytes: ByteArray): WasmPluginSignature? {
        val raw = parseWasmCustomSection(wasmBytes, SIGNATURE_SECTION) ?: return null
        return metadataJson.decodeFromString<WasmPluginSignature>(raw.decodeToString())
    }

    /**
     * Extracts optional host-managed translations from the `plugin_i18n` custom section.
     * Expected JSON format: `{ "en": { "key": "value" }, "de": { "key": "wert" } }`.
     */
    fun extractTranslations(wasmBytes: ByteArray): Map<String, Map<String, String>> {
        val raw = parseWasmCustomSection(wasmBytes, I18N_SECTION) ?: return emptyMap()
        return metadataJson.decodeFromString(raw.decodeToString())
    }

    /**
     * Returns a copy of [wasmBytes] with any [SIGNATURE_SECTION] custom section removed,
     * providing a deterministic payload for signature generation and verification.
     */
    fun computeSignablePayload(wasmBytes: ByteArray): ByteArray {
        validateWasmHeader(wasmBytes)
        val out = ByteArray(wasmBytes.size)
        wasmBytes.copyInto(out, destinationOffset = 0, startIndex = 0, endIndex = 8)
        var outPos = 8

        var pos = 8
        while (pos < wasmBytes.size) {
            val sectionStart = pos
            val sectionId = wasmBytes[pos].toInt() and 0xFF
            pos++

            val (size, afterSize) = readVarUInt32(wasmBytes, pos)
            val sectionEnd = afterSize + size
            if (sectionEnd < afterSize || sectionEnd > wasmBytes.size) {
                throw IllegalArgumentException("Malformed Wasm section length at offset $sectionStart")
            }

            var isSignatureSection = false
            if (sectionId == 0) {
                val (nameLen, afterNameLen) = readVarUInt32(wasmBytes, afterSize)
                val nameEnd = afterNameLen + nameLen
                if (nameEnd < afterNameLen || nameEnd > sectionEnd) {
                    throw IllegalArgumentException("Malformed Wasm custom section name at offset $sectionStart")
                }
                val name = wasmBytes.copyOfRange(afterNameLen, nameEnd).decodeToString()
                if (name == SIGNATURE_SECTION) {
                    isSignatureSection = true
                }
            }

            if (!isSignatureSection) {
                wasmBytes.copyInto(out, destinationOffset = outPos, startIndex = sectionStart, endIndex = sectionEnd)
                outPos += (sectionEnd - sectionStart)
            }
            pos = sectionEnd
        }

        return if (outPos == out.size) out else out.copyOf(outPos)
    }

    private fun parseWasmCustomSection(wasmBytes: ByteArray, targetSectionName: String): ByteArray? {
        validateWasmHeader(wasmBytes)
        var pos = 8

        while (pos < wasmBytes.size) {
            val sectionStart = pos
            val sectionId = wasmBytes[pos].toInt() and 0xFF
            pos++

            val (size, afterSize) = readVarUInt32(wasmBytes, pos)
            val sectionEnd = afterSize + size
            if (sectionEnd < afterSize || sectionEnd > wasmBytes.size) {
                throw IllegalArgumentException("Malformed Wasm section length at offset $sectionStart")
            }

            if (sectionId == 0) {
                val (nameLen, afterNameLen) = readVarUInt32(wasmBytes, afterSize)
                val nameEnd = afterNameLen + nameLen
                if (nameEnd < afterNameLen || nameEnd > sectionEnd) {
                    throw IllegalArgumentException("Malformed Wasm custom section name at offset $sectionStart")
                }
                val name = wasmBytes.copyOfRange(afterNameLen, nameEnd).decodeToString()
                if (name == targetSectionName) {
                    return wasmBytes.copyOfRange(nameEnd, sectionEnd)
                }
            }

            pos = sectionEnd
        }

        return null
    }

    private fun validateWasmHeader(wasmBytes: ByteArray) {
        if (wasmBytes.size < 8) {
            throw IllegalArgumentException("Wasm binary too short (${wasmBytes.size} bytes)")
        }
        if (wasmBytes[0] != 0x00.toByte() ||
            wasmBytes[1] != 0x61.toByte() ||
            wasmBytes[2] != 0x73.toByte() ||
            wasmBytes[3] != 0x6d.toByte()
        ) {
            throw IllegalArgumentException("Invalid Wasm magic number")
        }
    }

    private fun readVarUInt32(bytes: ByteArray, startPos: Int): Pair<Int, Int> {
        var pos = startPos
        var result = 0
        var shift = 0
        while (true) {
            if (pos >= bytes.size) {
                throw IllegalArgumentException("Unexpected EOF while reading LEB128 varint at offset $startPos")
            }
            if (shift >= 35) {
                throw IllegalArgumentException("LEB128 varint overflow at offset $startPos")
            }
            val b = bytes[pos].toInt() and 0xFF
            pos++
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) {
                return result to pos
            }
            shift += 7
        }
    }
}

@Serializable
internal data class WasmPluginMetadata(
    val name: String,
    val description: String = "",
    val namespace: String,
    val version: String,
    val capabilities: List<String> = emptyList(),
    val publishedEvents: List<String> = emptyList(),
    val subscribedEvents: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    val contracts: List<String> = emptyList(),
) {
    fun toPluginMeta(): PluginMeta {
        return PluginMeta(
            name = name,
            description = description,
            namespace = namespace,
            version = version,
            capabilities = capabilities,
            publishedEvents = publishedEvents,
            subscribedEvents = subscribedEvents,
            dependencies = dependencies,
            contracts = contracts,
        )
    }
}
