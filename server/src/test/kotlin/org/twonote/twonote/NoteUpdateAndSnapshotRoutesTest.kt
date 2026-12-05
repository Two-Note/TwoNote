package org.twonote.twonote

import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.encodeToString
import org.twonote.sync.api.ConfirmSnapshotRequest
import org.twonote.sync.api.CreateWorkspaceRequest
import org.twonote.sync.api.NoteKeyRequest
import org.twonote.sync.api.NoteUpdateDto
import org.twonote.sync.api.PrepareSnapshotResponse
import org.twonote.sync.api.PushUpdateRequest
import org.twonote.sync.api.PushUpdateResponse
import org.twonote.sync.api.RegisterNoteRequest
import org.twonote.sync.api.RegisterNoteResponse
import org.twonote.sync.api.SnapshotResponse
import org.twonote.sync.api.WorkspaceResponse
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NoteUpdateAndSnapshotRoutesTest {

    private fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray())

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.setupNote(
        h: SyncTestHarness,
        withKey: Boolean = true,
    ): String {
        val ws = h.json.decodeFromString<WorkspaceResponse>(
            client.post("/workspaces") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(CreateWorkspaceRequest("WS")))
            }.bodyAsText()
        )
        val note = h.json.decodeFromString<RegisterNoteResponse>(
            client.post("/workspaces/${ws.id}/notes") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(RegisterNoteRequest("note.md")))
            }.bodyAsText()
        )
        if (withKey) {
            client.put("/notes/${note.noteId}/key") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(NoteKeyRequest(b64("note-key"))))
            }
        }
        return note.noteId
    }

    @Test
    fun `push updates requires note key and assigns monotonic seq`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val noteNoKey = setupNote(h, withKey = false)
        val noKeyResp = client.post("/notes/$noteNoKey/updates") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(PushUpdateRequest("dev-1", "", b64("delta-1"))))
        }
        assertEquals(HttpStatusCode.Forbidden, noKeyResp.status)

        val noteId = setupNote(h, withKey = true)
        val r1 = h.json.decodeFromString<PushUpdateResponse>(
            client.post("/notes/$noteId/updates") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(PushUpdateRequest("dev-1", "", b64("delta-1"))))
            }.bodyAsText()
        )
        val r2 = h.json.decodeFromString<PushUpdateResponse>(
            client.post("/notes/$noteId/updates") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(PushUpdateRequest("dev-1", "", b64("delta-2"))))
            }.bodyAsText()
        )
        assertEquals(1L, r1.seq)
        assertEquals(2L, r2.seq)

        val pulled = h.json.decodeFromString<List<NoteUpdateDto>>(
            client.get("/notes/$noteId/updates?since=1") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertEquals(1, pulled.size)
        assertEquals(2L, pulled.first().seq)
        assertEquals(b64("delta-2"), pulled.first().ciphertext)
    }

    @Test
    fun `unconfirmed snapshot is not returned by GET snapshot and wrong noteId cannot confirm`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val noteA = setupNote(h)
        val noteB = setupNote(h)

        // Initially no snapshot -> 204
        val empty = client.get("/notes/$noteA/snapshot") { with(h) { bearer("alice") } }
        assertEquals(HttpStatusCode.NoContent, empty.status)

        // Prepare snapshot on noteA without confirming
        val prepared = h.json.decodeFromString<PrepareSnapshotResponse>(
            client.post("/notes/$noteA/snapshot/prepare") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertTrue(prepared.presignedPutUrl.startsWith("https://s3.test/put/"))

        // Still 204 because unconfirmed
        val stillEmpty = client.get("/notes/$noteA/snapshot") { with(h) { bearer("alice") } }
        assertEquals(HttpStatusCode.NoContent, stillEmpty.status)

        // Confirming under noteB must fail with 404
        val wrongNoteConfirm = client.post("/notes/$noteB/snapshot/confirm") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(ConfirmSnapshotRequest(prepared.snapshotId, seqUpTo = 42L)))
        }
        assertEquals(HttpStatusCode.NotFound, wrongNoteConfirm.status)

        // Confirm under noteA -> 204, then GET returns it
        val okConfirm = client.post("/notes/$noteA/snapshot/confirm") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(ConfirmSnapshotRequest(prepared.snapshotId, seqUpTo = 42L)))
        }
        assertEquals(HttpStatusCode.NoContent, okConfirm.status)

        val latestResp = client.get("/notes/$noteA/snapshot") { with(h) { bearer("alice") } }
        assertEquals(HttpStatusCode.OK, latestResp.status)
        val latest = h.json.decodeFromString<SnapshotResponse>(latestResp.bodyAsText())
        assertEquals(42L, latest.seqUpTo)
        assertTrue(latest.presignedGetUrl.startsWith("https://s3.test/get/"))

        // Confirming a newer snapshot deletes the older snapshot object from S3
        val prepared2 = h.json.decodeFromString<PrepareSnapshotResponse>(
            client.post("/notes/$noteA/snapshot/prepare") { with(h) { bearer("alice") } }.bodyAsText()
        )
        val okConfirm2 = client.post("/notes/$noteA/snapshot/confirm") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(ConfirmSnapshotRequest(prepared2.snapshotId, seqUpTo = 100L)))
        }
        assertEquals(HttpStatusCode.NoContent, okConfirm2.status)
        assertEquals(listOf(latest.s3Key), h.s3.deletedKeys)
    }
}
