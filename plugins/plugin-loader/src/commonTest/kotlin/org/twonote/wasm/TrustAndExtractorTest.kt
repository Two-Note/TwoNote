package org.twonote.wasm

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.EdDSA
import kotlinx.coroutines.test.runTest
import org.twonote.api.SecurityException
import org.twonote.plugins.loader.PluginTrustManager
import org.twonote.plugins.loader.TrustStoreSnapshot
import org.twonote.plugins.loader.TrustVerificationResult
import org.twonote.kernel.kernelJson
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalEncodingApi::class)
class TrustAndExtractorTest {

    private fun buildCustomSection(name: String, payload: ByteArray): ByteArray {
        val nameBytes = name.encodeToByteArray()
        val body = encodeVarUInt(nameBytes.size) + nameBytes + payload
        return byteArrayOf(0x00) + encodeVarUInt(body.size) + body
    }

    private fun encodeVarUInt(value: Int): ByteArray {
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

    private fun minimalWasmWithMetadata(metaJson: String): ByteArray {
        val header = byteArrayOf(0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00)
        return header + buildCustomSection("plugin_metadata", metaJson.encodeToByteArray())
    }

    @Test
    fun `extractor parses contracts and rejects malformed LEB128`() {
        val wasm = minimalWasmWithMetadata(
            """{"name":"Test","namespace":"org.twonote.test","version":"1.0.0","contracts":["org.twonote.contract.editor_layer"]}"""
        )
        val meta = WasmMetadataExtractor.extractMetadata(wasm)
        assertEquals(listOf("org.twonote.contract.editor_layer"), meta.contracts)

        val truncated = byteArrayOf(0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00, 0x00, 0x80.toByte())
        assertFailsWith<IllegalArgumentException> {
            WasmMetadataExtractor.extractMetadata(truncated)
        }
    }

    @Test
    fun `trust manager verifies Ed25519 signature, enforces TOFU, and rejects signer mismatch`() = runTest {
        val provider = CryptographyProvider.Default
        val eddsa = provider.get(EdDSA)
        val keyPairA = eddsa.keyPairGenerator(EdDSA.Curve.Ed25519).generateKey()
        val keyPairB = eddsa.keyPairGenerator(EdDSA.Curve.Ed25519).generateKey()

        val pubA = Base64.encode(keyPairA.publicKey.encodeToByteArray(EdDSA.PublicKey.Format.RAW))
        val pubB = Base64.encode(keyPairB.publicKey.encodeToByteArray(EdDSA.PublicKey.Format.RAW))

        val baseWasm = minimalWasmWithMetadata(
            """{"name":"Signed","namespace":"org.twonote.signed","version":"1.0.0","capabilities":["org.twonote.io.workspace.read"]}"""
        )
        val sigA = Base64.encode(keyPairA.privateKey.signatureGenerator().generateSignature(baseWasm))
        val sigSectionA = buildCustomSection(
            "plugin_signature",
            kernelJson.encodeToString(WasmPluginSignature.serializer(), WasmPluginSignature("Ed25519", pubA, sigA)).encodeToByteArray()
        )
        val signedWasmA = baseWasm + sigSectionA

        var persisted = TrustStoreSnapshot()
        val trustManager = PluginTrustManager(
            allowUnsignedInDev = false,
            loadStore = { persisted },
            saveStore = { persisted = it },
        )

        // Unsigned binary must fail
        assertFailsWith<SecurityException> {
            val meta = WasmMetadataExtractor.extractMetadata(baseWasm)
            trustManager.verifyForLoad(meta, baseWasm)
        }

        // First load of signed plugin requires TOFU approval
        val meta = WasmMetadataExtractor.extractMetadata(signedWasmA)
        val firstCheck = trustManager.verifyForLoad(meta, signedWasmA)
        val approval = assertIs<TrustVerificationResult.ApprovalRequired>(firstCheck)

        // Approve
        trustManager.approve(meta, approval.signature.publicKeyBase64, approval.sha256Hex)
        val secondCheck = trustManager.verifyForLoad(meta, signedWasmA)
        assertIs<TrustVerificationResult.Trusted>(secondCheck)

        // Upgrade signed by a different key must be rejected
        val sigB = Base64.encode(keyPairB.privateKey.signatureGenerator().generateSignature(baseWasm))
        val signedWasmB = baseWasm + buildCustomSection(
            "plugin_signature",
            kernelJson.encodeToString(WasmPluginSignature.serializer(), WasmPluginSignature("Ed25519", pubB, sigB)).encodeToByteArray()
        )
        assertFailsWith<SecurityException> {
            trustManager.verifyForLoad(meta, signedWasmB)
        }
    }

    @Test
    fun `trust manager returns updated record on same-signer upgrade and persists auto-approved capabilities`() = runTest {
        val provider = CryptographyProvider.Default
        val eddsa = provider.get(EdDSA)
        val keyPair = eddsa.keyPairGenerator(EdDSA.Curve.Ed25519).generateKey()
        val pub = Base64.encode(keyPair.publicKey.encodeToByteArray(EdDSA.PublicKey.Format.RAW))

        suspend fun signWasm(metaJson: String): ByteArray {
            val base = minimalWasmWithMetadata(metaJson)
            val sig = Base64.encode(keyPair.privateKey.signatureGenerator().generateSignature(base))
            return base + buildCustomSection(
                "plugin_signature",
                kernelJson.encodeToString(WasmPluginSignature.serializer(), WasmPluginSignature("Ed25519", pub, sig)).encodeToByteArray()
            )
        }

        val v1Wasm = signWasm("""{"name":"Upgradable","namespace":"org.twonote.up","version":"1.0.0","capabilities":["cap.a"]}""")
        val v1Meta = WasmMetadataExtractor.extractMetadata(v1Wasm)

        var persisted = TrustStoreSnapshot()
        val trustManager = PluginTrustManager(
            autoApproveTrusted = true,
            loadStore = { persisted },
            saveStore = { persisted = it },
        )

        val res1 = assertIs<TrustVerificationResult.Trusted>(trustManager.verifyForLoad(v1Meta, v1Wasm))
        val hash1 = res1.record?.sha256Hex
        assertEquals(listOf("cap.a"), res1.record?.grantedCapabilities)

        // Upgrade with new hash and new capability under autoApproveTrusted = true
        val v2Wasm = signWasm("""{"name":"Upgradable","namespace":"org.twonote.up","version":"2.0.0","capabilities":["cap.a","cap.b"]}""")
        val v2Meta = WasmMetadataExtractor.extractMetadata(v2Wasm)
        val res2 = assertIs<TrustVerificationResult.Trusted>(trustManager.verifyForLoad(v2Meta, v2Wasm))

        assertTrue(res2.record?.sha256Hex != hash1, "Returned Trusted record should have updated sha256Hex")
        assertEquals(listOf("cap.a", "cap.b"), res2.record?.grantedCapabilities)
        assertEquals(listOf("cap.a", "cap.b"), persisted.records["org.twonote.up"]?.grantedCapabilities)
    }

    @Test
    fun `UIDescriptor deserializes Material 3 and Canvas nodes`() {
        val raw = """
            {
              "type": "Column",
              "id": "root",
              "spacingDp": 12,
              "children": [
                {"type": "Text", "id": "t1", "content": "Header", "role": "TITLE"},
                {"type": "IconButton", "id": "ib1", "name": "settings", "content_description": "Settings", "action_id": "open_settings"},
                {"type": "Canvas", "id": "c1", "heightDp": 100, "commands": [{"type": "Line", "x1": 0, "y1": 0, "x2": 10, "y2": 10}]}
              ]
            }
        """.trimIndent()
        val desc = kernelJson.decodeFromString<UIDescriptor>(raw)
        val col = assertIs<UIDescriptor.Column>(desc)
        assertEquals(3, col.children.size)
        assertTrue(col.children[2] is UIDescriptor.Canvas)
    }

    @Test
    fun `namespace validation rejects path traversal and invalid characters`() {
        val badNamespaces = listOf("../settings", "org/twonote/bad", "org\\bad", "", ".hidden", "has space")
        for (ns in badNamespaces) {
            val wasm = minimalWasmWithMetadata("""{"name":"Bad","namespace":"$ns","version":"1.0.0"}""")
            assertFailsWith<IllegalArgumentException>("Expected rejection for '$ns'") {
                WasmMetadataExtractor.extractMetadata(wasm)
            }
        }
    }

    @Test
    fun `extractTranslations parses plugin_i18n and resolveTranslation formats with fallback`() {
        val header = byteArrayOf(0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00)
        val metaSection = buildCustomSection(
            "plugin_metadata",
            """{"name":"Counter","namespace":"org.twonote.counter","version":"0.2.0"}""".encodeToByteArray()
        )
        val i18nSection = buildCustomSection(
            "plugin_i18n",
            """{"en":{"title":"Counter","count":"Count: {0}"},"de":{"title":"Zähler","count":"Anzahl: {0}"}}""".encodeToByteArray()
        )
        val wasm = header + metaSection + i18nSection

        val translations = WasmMetadataExtractor.extractTranslations(wasm)
        assertEquals("Zähler", translations["de"]?.get("title"))

        val dummyInstance = object : WasmInstance {
            override fun callExported(functionName: String, vararg args: String) = ""
            override fun callExportedI32(functionName: String, vararg args: Int) = 0
            override fun callExportedVoid(functionName: String, vararg args: Int) {}
            override fun setHostFunctionHandler(module: String, name: String, handler: HostFunctionHandler) {}
            override fun readString(ptr: UInt, len: UInt) = ""
            override fun writeString(s: String, ptr: UInt, maxLen: UInt) = 0U
            override fun allocate(size: UInt) = 0U
            override fun deallocate(ptr: UInt, size: UInt) {}
            override fun readNullTerminatedString(ptr: UInt, maxBytes: Int) = "" to 0
            override fun memory() = ByteArray(0)
            override fun close() {}
        }
        val meta = WasmMetadataExtractor.extractMetadata(wasm)
        val bridge = WasmPluginBridge(dummyInstance, meta, translations)

        assertEquals("Counter", bridge.resolveTranslation("@i18n:title", "en"))
        assertEquals("Zähler", bridge.resolveTranslation("@i18n:title", "de"))
        // Falls back to "en" for unsupported locale
        assertEquals("Count: 42", bridge.resolveTranslation("@i18n:count\u001F42", "fr"))
        // Non-prefixed strings pass through unchanged
        assertEquals("Literal", bridge.resolveTranslation("Literal", "de"))
    }
}
