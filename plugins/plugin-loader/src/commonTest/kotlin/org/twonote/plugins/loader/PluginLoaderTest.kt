package org.twonote.plugins.loader

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.EdDSA
import kotlinx.coroutines.test.runTest
import org.twonote.api.CapabilityVisibility
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteBytesRequest
import org.twonote.api.models.LogLevel
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.kernel.CoreTwoNoteKernel
import org.twonote.kernel.NamespacedTwoNoteKernel
import org.twonote.kernel.PluginManager
import org.twonote.kernel.kernelJson
import org.twonote.kernel.logging.ILogger
import org.twonote.wasm.WasmPluginSignature
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private object NoOpLoaderLogger : ILogger {
    override fun log(level: LogLevel, message: String, context: String?, throwable: Throwable?) {}
}

@OptIn(ExperimentalEncodingApi::class)
class PluginLoaderTest {

    private fun buildCustomSection(name: String, payload: ByteArray): ByteArray {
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

    private fun minimalWasm(namespace: String): ByteArray {
        val header = byteArrayOf(0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00)
        val meta = """{"name":"Test","namespace":"$namespace","version":"1.0.0"}"""
        return header + buildCustomSection("plugin_metadata", meta.encodeToByteArray())
    }

    private fun createMockIoPlugin(files: MutableMap<String, ByteArray>): Plugin = object : Plugin {
        override val metadata = PluginMeta("IO", "Mock IO", "org.twonote.io", "1.0.0")
        override suspend fun load(kernel: TwoNoteKernel) {
            kernel.registerCapabilityInternal("global.list", CapabilityVisibility.PUBLIC, String::class, List::class) {
                files.keys.toList()
            }
            kernel.registerCapabilityInternal("global.read", CapabilityVisibility.PUBLIC, FileOperation::class, String::class) { op ->
                files[(op as FileOperation).path]?.decodeToString() ?: ""
            }
            kernel.registerCapabilityInternal("global.read_raw", CapabilityVisibility.PUBLIC, FileOperation::class, ByteArray::class) { op ->
                files[(op as FileOperation).path] ?: ByteArray(0)
            }
            kernel.registerCapabilityInternal("global.write", CapabilityVisibility.PUBLIC, org.twonote.api.models.FileWriteRequest::class, Unit::class) { req ->
                val r = req as org.twonote.api.models.FileWriteRequest
                files[r.path] = r.content.encodeToByteArray()
                Unit
            }
            kernel.registerCapabilityInternal("global.write_raw", CapabilityVisibility.PUBLIC, FileWriteBytesRequest::class, Unit::class) { req ->
                val r = req as FileWriteBytesRequest
                files[r.path] = r.content
                Unit
            }
            kernel.registerCapabilityInternal("global.delete", CapabilityVisibility.PUBLIC, FileOperation::class, Unit::class) { op ->
                files.remove((op as FileOperation).path)
                Unit
            }
        }
    }

    @Test
    fun `install_wasm rejects path traversal and approve_trust validates pending request`() = runTest {
        val files = mutableMapOf<String, ByteArray>()
        val core = CoreTwoNoteKernel(logger = NoOpLoaderLogger)
        val manager = PluginManager(core)
        val loader = PluginLoaderPlugin(allowUnsignedInDev = false)
        manager.start(listOf(createMockIoPlugin(files), loader))
        val callerKernel = NamespacedTwoNoteKernel(
            core,
            PluginMeta(
                name = "Caller",
                description = "Store",
                namespace = "org.twonote.plugin-store",
                version = "1.0.0",
                capabilities = listOf("org.twonote.plugin-loader.*"),
            )
        )

        // Path traversal namespace must be rejected
        val evilWasm = minimalWasm("../settings")
        val evilRes = callerKernel.sendRequest<InstallWasmResult>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "install_wasm",
            payload = InstallWasmRequest(Base64.encode(evilWasm)),
        ).getOrThrow()
        assertEquals(InstallStatus.REJECTED, evilRes.status)

        // Signed plugin enters PENDING_APPROVAL
        val eddsa = CryptographyProvider.Default.get(EdDSA)
        val keyPair = eddsa.keyPairGenerator(EdDSA.Curve.Ed25519).generateKey()
        val pub = Base64.encode(keyPair.publicKey.encodeToByteArray(EdDSA.PublicKey.Format.RAW))
        val base = minimalWasm("com.example.valid")
        val sig = Base64.encode(keyPair.privateKey.signatureGenerator().generateSignature(base))
        val signed = base + buildCustomSection(
            "plugin_signature",
            kernelJson.encodeToString(WasmPluginSignature.serializer(), WasmPluginSignature("Ed25519", pub, sig)).encodeToByteArray()
        )

        val res = callerKernel.sendRequest<InstallWasmResult>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "install_wasm",
            payload = InstallWasmRequest(Base64.encode(signed)),
        ).getOrThrow()
        assertEquals(InstallStatus.PENDING_APPROVAL, res.status)
        val approval = assertNotNull(res.approvalRequest)

        // Forged sha256Hex must be rejected by approve_trust
        val forgedOk = callerKernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "approve_trust",
            payload = approval.copy(sha256Hex = "0000"),
        ).getOrThrow()
        assertFalse(forgedOk)

        // Uninstall cleans up file even if not loaded
        files["plugins/com.example.valid.wasm"] = signed
        val uninstalled = callerKernel.sendRequest<Boolean>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "uninstall",
            payload = "com.example.valid",
        ).getOrThrow()
        assertTrue(uninstalled)
        assertFalse(files.containsKey("plugins/com.example.valid.wasm"))
    }

    @Test
    fun `disabled trusted plugin remains in list_installed with enabled false`() = runTest {
        val files = mutableMapOf<String, ByteArray>()
        val core = CoreTwoNoteKernel(logger = NoOpLoaderLogger)
        val manager = PluginManager(core)
        val eddsa = CryptographyProvider.Default.get(EdDSA)
        val keyPair = eddsa.keyPairGenerator(EdDSA.Curve.Ed25519).generateKey()
        val pub = Base64.encode(keyPair.publicKey.encodeToByteArray(EdDSA.PublicKey.Format.RAW))

        val trustSnapshot = TrustStoreSnapshot(
            records = mapOf(
                "com.example.disabled" to TrustedPluginRecord(
                    namespace = "com.example.disabled",
                    signerPublicKeyBase64 = pub,
                    grantedCapabilities = emptyList(),
                    sha256Hex = "abc",
                    enabled = false,
                )
            )
        )
        files["plugins/trust_store.json"] = kernelJson.encodeToString(TrustStoreSnapshot.serializer(), trustSnapshot).encodeToByteArray()

        val loader = PluginLoaderPlugin(allowUnsignedInDev = false)
        manager.start(listOf(createMockIoPlugin(files), loader))
        val callerKernel = NamespacedTwoNoteKernel(
            core,
            PluginMeta(
                name = "Caller",
                description = "Store",
                namespace = "org.twonote.plugin-store",
                version = "1.0.0",
                capabilities = listOf("org.twonote.plugin-loader.*"),
            )
        )

        val installed = callerKernel.sendRequest<List<InstalledWasmPluginInfo>>(
            targetNamespace = "org.twonote.plugin-loader",
            action = "list_installed",
            payload = Unit,
        ).getOrThrow()
        assertEquals(1, installed.size)
        assertEquals("com.example.disabled", installed[0].namespace)
        assertFalse(installed[0].enabled)
    }
}
