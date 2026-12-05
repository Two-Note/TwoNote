package org.twonote.plugins.sync

import kotlinx.coroutines.test.runTest
import org.twonote.plugins.sync.crdt.NoteDocument
import org.twonote.plugins.sync.crypto.SyncCrypto
import org.twonote.plugins.sync.parser.TwoNoteParser
import org.twonote.sync.api.PushUpdateResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NoteSyncCoordinatorTest {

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
    fun `syncNote registers, pushes delta, and another device pulls and merges`() = runTest {
        val api = FakeSyncApi()
        val ws = api.createWorkspace("Default")

        // Device A
        val kernelA = FakeSyncKernel()
        val storeA = StateStore(kernelA)
        val indexA = NoteIndex(kernelA)
        val credsA = setupCreds(storeA)
        val coordA = NoteSyncCoordinator(kernelA, storeA, indexA, SnapshotManager(kernelA, storeA, indexA), "dev-A")

        kernelA.files["notes/welcome.md"] = "Hello from A".encodeToByteArray()
        coordA.syncNote("notes/welcome.md", ws.id, credsA, api, pullOnly = false)

        val noteId = indexA.noteIdForPath("notes/welcome.md")
        assertNotNull(noteId)
        assertEquals(1L, storeA.loadLastSeq(noteId))
        assertEquals(1, api.pullUpdates(noteId, 0L).size)

        // Device B (same user creds) pulls in pullOnly mode
        val kernelB = FakeSyncKernel()
        val storeB = StateStore(kernelB)
        val indexB = NoteIndex(kernelB)
        storeB.unlockSession(storeA.loadSessionPrivateKey()!!)
        storeB.saveVaultCredentials(credsA)
        val coordB = NoteSyncCoordinator(kernelB, storeB, indexB, SnapshotManager(kernelB, storeB, indexB), "dev-B")

        indexB.put("notes/welcome.md", noteId)
        coordB.syncNote("notes/welcome.md", ws.id, credsA, api, pullOnly = true)

        val pulledText = kernelB.files["notes/welcome.md"]?.decodeToString() ?: ""
        assertTrue(pulledText.contains("Hello from A"))
        assertEquals(1L, storeB.loadLastSeq(noteId))

        // Device A deletes the note -> soft-deleted on server and removed from index
        coordA.handleLocalDelete("notes/welcome.md", api)
        assertNull(indexA.noteIdForPath("notes/welcome.md"))
        assertTrue(api.listNotes(ws.id).first { it.noteId == noteId }.deleted)
    }

    @Test
    fun `syncNote throws NoteKeyUnavailableException when updates exist without server key`() = runTest {
        val api = FakeSyncApi()
        val ws = api.createWorkspace("Default")
        val reg = api.registerNote(ws.id, "orphan.md")
        api.pushUpdate(reg.noteId, "other-device", byteArrayOf(1, 2, 3, 4))

        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)
        val index = NoteIndex(kernel)
        val creds = setupCreds(store)
        index.put("orphan.md", reg.noteId)

        val coord = NoteSyncCoordinator(kernel, store, index, SnapshotManager(kernel, store, index), "dev-1")
        assertFailsWith<NoteKeyUnavailableException> {
            coord.syncNote("orphan.md", ws.id, creds, api, pullOnly = true)
        }
    }

    @Test
    fun `syncNote paginates pullUpdates across multiple pages in one cycle`() = runTest {
        val api = FakeSyncApi()
        val ws = api.createWorkspace("Default")

        val kernelA = FakeSyncKernel()
        val storeA = StateStore(kernelA)
        val indexA = NoteIndex(kernelA)
        val credsA = setupCreds(storeA)
        val coordA = NoteSyncCoordinator(kernelA, storeA, indexA, SnapshotManager(kernelA, storeA, indexA), "dev-A")

        // Push 5 distinct updates on Device A
        for (i in 1..5) {
            kernelA.files["notes/paged.md"] = "Line $i".encodeToByteArray()
            coordA.syncNote("notes/paged.md", ws.id, credsA, api, pullOnly = false)
        }
        val noteId = indexA.noteIdForPath("notes/paged.md")!!
        assertEquals(5L, storeA.loadLastSeq(noteId))

        // Device B pulls with pullPageLimit = 2 (requires 3 pages: 2 + 2 + 1)
        val kernelB = FakeSyncKernel()
        val storeB = StateStore(kernelB)
        val indexB = NoteIndex(kernelB)
        storeB.unlockSession(storeA.loadSessionPrivateKey()!!)
        storeB.saveVaultCredentials(credsA)
        val coordB = NoteSyncCoordinator(
            kernel = kernelB,
            stateStore = storeB,
            noteIndex = indexB,
            snapshots = SnapshotManager(kernelB, storeB, indexB),
            deviceId = "dev-B",
            pullPageLimit = 2,
        )

        indexB.put("notes/paged.md", noteId)
        coordB.syncNote("notes/paged.md", ws.id, credsA, api, pullOnly = true)

        assertEquals(5L, storeB.loadLastSeq(noteId))
        val pulledText = kernelB.files["notes/paged.md"]?.decodeToString() ?: ""
        assertTrue(pulledText.contains("Line 5"))
    }

    @Test
    fun `decryption failure clears local key cache without overwriting server key or advancing lastSeq`() = runTest {
        val api = FakeSyncApi()
        val ws = api.createWorkspace("Default")
        val reg = api.registerNote(ws.id, "secret.md")
        val realKey = SyncCrypto.generateNoteKey()
        val wrongKey = SyncCrypto.generateNoteKey()

        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)
        val index = NoteIndex(kernel)
        val creds = setupCreds(store)

        val realEncKeyB64 = b64(SyncCrypto.encryptNoteKey(realKey, kotlin.io.encoding.Base64.decode(creds.publicKey)))
        api.uploadNoteKey(reg.noteId, realEncKeyB64)
        // Cache a wrong key locally
        store.saveNoteKey(reg.noteId, b64(wrongKey))
        index.put("secret.md", reg.noteId)

        val doc = NoteDocument()
        doc.loadFromContent(TwoNoteParser.parse("Server text"))
        api.pushUpdate(reg.noteId, "other-dev", SyncCrypto.encryptNote(realKey, doc.encodeUpdate(null)))

        val coord = NoteSyncCoordinator(kernel, store, index, SnapshotManager(kernel, store, index), "dev-1")

        // Fails to decrypt with wrong cached key -> must never rekey on server
        assertFailsWith<Throwable> { coord.syncNote("secret.md", ws.id, creds, api, pullOnly = true) }
        assertEquals(0L, store.loadLastSeq(reg.noteId))
        assertEquals(realEncKeyB64, api.noteKeys[reg.noteId])

        // Local cache was cleared so next sync fetches real key and succeeds
        coord.syncNote("secret.md", ws.id, creds, api, pullOnly = true)
        assertEquals(1L, store.loadLastSeq(reg.noteId))
        assertTrue((kernel.files["secret.md"]?.decodeToString() ?: "").contains("Server text"))
    }

    @Test
    fun `concurrent push between pull and push does not skip missed sequence number`() = runTest {
        val baseApi = FakeSyncApi()
        val ws = baseApi.createWorkspace("Default")
        val reg = baseApi.registerNote(ws.id, "concurrent.md")

        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)
        val index = NoteIndex(kernel)
        val creds = setupCreds(store)
        index.put("concurrent.md", reg.noteId)
        kernel.files["concurrent.md"] = "Local edit".encodeToByteArray()

        // Simulate another device pushing seq=1 right before our push gets seq=2
        val concurrentApi = object : SyncApi by baseApi {
            override suspend fun pushUpdate(noteId: String, deviceId: String, ciphertext: ByteArray): PushUpdateResponse {
                baseApi.pushUpdate(noteId, "other-dev", ciphertext) // seq=1
                return baseApi.pushUpdate(noteId, deviceId, ciphertext) // seq=2
            }
        }
        val coord = NoteSyncCoordinator(kernel, store, index, SnapshotManager(kernel, store, index), "dev-1")
        coord.syncNote("concurrent.md", ws.id, creds, concurrentApi, pullOnly = false)

        // lastSeq must stay 0 so the next pull fetches seq=1
        assertEquals(0L, store.loadLastSeq(reg.noteId))
    }

    @Test
    fun `snapshot bootstrap preserves unpushed local edits on disk`() = runTest {
        val api = FakeSyncApi()
        val ws = api.createWorkspace("Default")
        val reg = api.registerNote(ws.id, "notes/boot.md")
        val noteKey = SyncCrypto.generateNoteKey()

        val kernel = FakeSyncKernel()
        val store = StateStore(kernel)
        val index = NoteIndex(kernel)
        val creds = setupCreds(store)

        val encKeyB64 = b64(SyncCrypto.encryptNoteKey(noteKey, kotlin.io.encoding.Base64.decode(creds.publicKey)))
        api.uploadNoteKey(reg.noteId, encKeyB64)

        // Upload a snapshot at seq=100
        val serverDoc = NoteDocument()
        serverDoc.loadFromContent(TwoNoteParser.parse("From snapshot"))
        val snapshots = SnapshotManager(kernel, store, index)
        snapshots.maybeCompact(reg.noteId, "notes/boot.md", noteKey, api, currentSeq = 100L, docState = serverDoc.encodeUpdate(null))

        // Fresh device has unpushed local content on disk before first sync
        val freshKernel = FakeSyncKernel()
        val freshStore = StateStore(freshKernel)
        val freshIndex = NoteIndex(freshKernel)
        freshStore.unlockSession(store.loadSessionPrivateKey()!!)
        freshStore.saveVaultCredentials(creds)
        freshIndex.put("notes/boot.md", reg.noteId)
        freshKernel.files["notes/boot.md"] = "Unpushed local edit".encodeToByteArray()

        val freshCoord = NoteSyncCoordinator(freshKernel, freshStore, freshIndex, SnapshotManager(freshKernel, freshStore, freshIndex), "dev-fresh")
        freshCoord.syncNote("notes/boot.md", ws.id, creds, api, pullOnly = false)

        val finalDisk = freshKernel.files["notes/boot.md"]?.decodeToString() ?: ""
        assertTrue(finalDisk.contains("Unpushed local edit"), "Expected local edit to be preserved, got: $finalDisk")
    }
}
