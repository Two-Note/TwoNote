package org.twonote.plugins.store

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.EdDSA
import dev.whyoleg.cryptography.algorithms.SHA256
import kotlinx.coroutines.test.runTest
import org.twonote.api.SecurityException
import org.twonote.api.contracts.CoreContracts
import org.twonote.kernel.kernelJson
import org.twonote.wasm.WasmPluginSignature
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalEncodingApi::class)
class PluginStoreTest {

    @Test
    fun `registry index deserializes cleanly`() {
        val raw = """
            {
              "plugins": [
                {
                  "id": "md-rs",
                  "name": "Markdown RS",
                  "description": "Rust markdown layer",
                  "namespace": "org.twonote.wasm.markdown",
                  "version": "1.0.0",
                  "downloadUrl": "https://plugins.twonote.de/md.wasm",
                  "contracts": ["${CoreContracts.EDITOR_LAYER}"],
                  "capabilities": ["org.twonote.editor.*"]
                }
              ]
            }
        """.trimIndent()
        val index = kernelJson.decodeFromString(PluginRegistryIndex.serializer(), raw)
        assertEquals(1, index.plugins.size)
        assertEquals("org.twonote.wasm.markdown", index.plugins.first().namespace)
        assertEquals(listOf(CoreContracts.EDITOR_LAYER), index.plugins.first().contracts)
    }

    @Test
    fun `validateRegistryUrl rejects cleartext remote http and allows https or localhost`() {
        PluginStorePlugin.validateRegistryUrl("https://plugins.twonote.de/registry.json")
        PluginStorePlugin.validateRegistryUrl("http://localhost:8080/registry.json")
        PluginStorePlugin.validateRegistryUrl("http://127.0.0.1:8080/plugin.wasm")
        assertFailsWith<IllegalArgumentException> {
            PluginStorePlugin.validateRegistryUrl("http://evil.example.com/plugin.wasm")
        }
    }

    @Test
    fun `verifyDownloadedPlugin checks namespace, signer key, and sha256`() = runTest {
        fun buildCustomSection(name: String, payload: ByteArray): ByteArray {
            val nameBytes = name.encodeToByteArray()
            fun encodeVarUInt(value: Int): ByteArray {
                var v = value
                val out = mutableListOf<Byte>()
                do {
                    var b = v and 0x7F
                    v = v ushr 7
                    if (v != 0) b = b or 0x80
                    out.add(b.toByte())
                } while (v != 0)
                return out.toByteArray()
            }
            val body = encodeVarUInt(nameBytes.size) + nameBytes + payload
            return byteArrayOf(0x00) + encodeVarUInt(body.size) + body
        }

        val header = byteArrayOf(0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00)
        val meta = """{"name":"Test","namespace":"com.example.good","version":"1.0.0"}"""
        val base = header + buildCustomSection("plugin_metadata", meta.encodeToByteArray())

        val eddsa = CryptographyProvider.Default.get(EdDSA)
        val keyPair = eddsa.keyPairGenerator(EdDSA.Curve.Ed25519).generateKey()
        val pub = Base64.encode(keyPair.publicKey.encodeToByteArray(EdDSA.PublicKey.Format.RAW))
        val sig = Base64.encode(keyPair.privateKey.signatureGenerator().generateSignature(base))
        val signed = base + buildCustomSection(
            "plugin_signature",
            kernelJson.encodeToString(WasmPluginSignature.serializer(), WasmPluginSignature("Ed25519", pub, sig)).encodeToByteArray()
        )
        val sha256Hex = CryptographyProvider.Default.get(SHA256).hasher().hash(base).joinToString("") { b ->
            val h = (b.toInt() and 0xFF).toString(16)
            if (h.length == 1) "0$h" else h
        }

        val validEntry = RegistryPluginEntry(
            id = "good",
            name = "Good",
            namespace = "com.example.good",
            version = "1.0.0",
            downloadUrl = "https://plugins.twonote.de/good.wasm",
            sha256Hex = sha256Hex,
            signerPublicKeyBase64 = pub,
        )
        PluginStorePlugin.verifyDownloadedPlugin(signed, validEntry)

        assertFailsWith<SecurityException> {
            PluginStorePlugin.verifyDownloadedPlugin(signed, validEntry.copy(sha256Hex = "deadbeef"))
        }
        assertFailsWith<SecurityException> {
            PluginStorePlugin.verifyDownloadedPlugin(signed, validEntry.copy(namespace = "com.example.other"))
        }
    }

    @Test
    fun `normalizeRegistryUrl appends registry json when omitted`() {
        assertEquals(
            "https://di0ik.github.io/TwoNoteRegistry/registry.json",
            PluginStorePlugin.normalizeRegistryUrl("https://di0ik.github.io/TwoNoteRegistry"),
        )
        assertEquals(
            "https://di0ik.github.io/TwoNoteRegistry/registry.json",
            PluginStorePlugin.normalizeRegistryUrl("https://di0ik.github.io/TwoNoteRegistry/ "),
        )
        assertEquals(
            "https://di0ik.github.io/TwoNoteRegistry/registry.json",
            PluginStorePlugin.normalizeRegistryUrl("https://di0ik.github.io/TwoNoteRegistry/registry.json"),
        )
        assertEquals(
            "https://example.com/custom.json?v=1",
            PluginStorePlugin.normalizeRegistryUrl("https://example.com/custom.json?v=1"),
        )
    }
}
