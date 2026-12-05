package org.twonote.plugins.sync

import kotlinx.coroutines.test.runTest
import org.twonote.plugins.sync.crypto.SyncCrypto
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkspaceSyncManagerTest {

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun b64(bytes: ByteArray): String = kotlin.io.encoding.Base64.encode(bytes)

    private suspend fun setupCreds(store: StateStore): StateStore.VaultCredentials {
        val (pub, priv) = SyncCrypto.generateKeyPair()
        store.unlockSession(b64(priv))
        val creds = StateStore.VaultCredentials(
            publicKey = b64(pub),
            encryptedPrivateKey = "",
            kdfSalt = "",
            kdfIterations = 1,
            recoveryEncryptedPrivKey = "",
            recoveryKdfSalt = "",
        )
        store.saveVaultCredentials(creds)
        return creds
    }

    @Test
    fun `uploads new local file, downloads new server file, and propagates deletes`() = runTest {
        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)
        val creds = setupCreds(store)
        val api = FakeSyncApi()
        val manager = WorkspaceSyncManager(kernel, store)

        // 1. Local-only file -> uploaded
        val localBytes = "hello-image".encodeToByteArray()
        kernel.files["assets/local.png"] = localBytes
        manager.syncWorkspaceFiles("ws-1", api, creds, pullOnly = false)

        val serverFiles = api.listWorkspaceFiles("ws-1")
        assertEquals(1, serverFiles.size)
        assertEquals("assets/local.png", serverFiles.first().path)

        // 2. Simulate another device uploading a second file -> downloaded on pullOnly
        val wsKey = kotlin.io.encoding.Base64.decode(store.loadWorkspaceKey("ws-1")!!)
        val remoteBytes = "remote-pdf".encodeToByteArray()
        val remoteHash = SyncCrypto.sha256Hex(remoteBytes)
        val prep = api.prepareWorkspaceFile("ws-1", "docs/spec.pdf", remoteHash)
        api.uploadWorkspaceFile(prep.presignedPutUrl, SyncCrypto.encryptNote(wsKey, remoteBytes))

        manager.syncWorkspaceFiles("ws-1", api, creds, pullOnly = true)
        assertContentEquals(remoteBytes, kernel.files["docs/spec.pdf"])

        // 3. Delete local.png locally -> deleted on server on full sync
        kernel.files.remove("assets/local.png")
        manager.syncWorkspaceFiles("ws-1", api, creds, pullOnly = false)
        assertNull(api.listWorkspaceFiles("ws-1").firstOrNull { it.path == "assets/local.png" })

        // 4. Delete docs/spec.pdf on server -> deleted locally
        api.deleteWorkspaceFile("ws-1", prep.fileId)
        manager.syncWorkspaceFiles("ws-1", api, creds, pullOnly = true)
        assertFalse("docs/spec.pdf" in kernel.files)
    }

    @Test
    fun `pullOnly skips uploading new local files`() = runTest {
        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)
        val creds = setupCreds(store)
        val api = FakeSyncApi()
        val manager = WorkspaceSyncManager(kernel, store)

        kernel.files["assets/new.png"] = byteArrayOf(1, 2, 3)
        manager.syncWorkspaceFiles("ws-1", api, creds, pullOnly = true)

        assertTrue(api.listWorkspaceFiles("ws-1").isEmpty())
    }

    @Test
    fun `transient error on getWorkspaceKeyOrNull does not overwrite server key`() = runTest {
        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)
        val creds = setupCreds(store)
        val existingEncKey = "existing-server-key-b64"
        val baseApi = FakeSyncApi().apply {
            workspaceKeys["ws-1"] = existingEncKey
        }
        val failingKeyApi = object : SyncApi by baseApi {
            override suspend fun getWorkspaceKeyOrNull(workspaceId: String) =
                throw SyncApiException(500, "Server error")
        }
        val manager = WorkspaceSyncManager(kernel, store)

        assertFailsWith<SyncApiException> {
            manager.syncWorkspaceFiles("ws-1", failingKeyApi, creds, pullOnly = false)
        }
        assertEquals(existingEncKey, baseApi.workspaceKeys["ws-1"])
    }

    @Test
    fun `pullOnly with null serverHash and modified local file still uploads on next full sync`() = runTest {
        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)
        val creds = setupCreds(store)
        val api = FakeSyncApi()
        val manager = WorkspaceSyncManager(kernel, store)

        // Initial full sync to establish workspace key and synced file state
        val initialBytes = "v1".encodeToByteArray()
        kernel.files["assets/legacy.bin"] = initialBytes
        manager.syncWorkspaceFiles("ws-1", api, creds, pullOnly = false)

        // Simulate legacy pre-V9 server record with null contentHash
        val existingItem = api.workspaceFiles["ws-1"]!!["assets/legacy.bin"]!!
        api.workspaceFiles["ws-1"]!!["assets/legacy.bin"] = existingItem.copy(contentHash = null)

        // Modify file locally and run pullOnly = true
        val modifiedBytes = "v2-modified".encodeToByteArray()
        kernel.files["assets/legacy.bin"] = modifiedBytes
        manager.syncWorkspaceFiles("ws-1", api, creds, pullOnly = true)

        // Server hash must still be null (not uploaded yet)
        assertNull(api.workspaceFiles["ws-1"]!!["assets/legacy.bin"]!!.contentHash)

        // Next full sync must upload the modified file and set the new hash
        manager.syncWorkspaceFiles("ws-1", api, creds, pullOnly = false)
        assertEquals(
            SyncCrypto.sha256Hex(modifiedBytes),
            api.workspaceFiles["ws-1"]!!["assets/legacy.bin"]!!.contentHash,
        )
    }
}
