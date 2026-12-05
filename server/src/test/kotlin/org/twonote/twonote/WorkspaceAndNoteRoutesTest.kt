package org.twonote.twonote

import io.ktor.client.request.delete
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
import org.twonote.sync.api.CreateWorkspaceRequest
import org.twonote.sync.api.NoteKeyRequest
import org.twonote.sync.api.NoteKeyResponse
import org.twonote.sync.api.NoteListItem
import org.twonote.sync.api.RegisterNoteRequest
import org.twonote.sync.api.RegisterNoteResponse
import org.twonote.sync.api.ShareNoteRequest
import org.twonote.sync.api.WorkspaceResponse
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkspaceAndNoteRoutesTest {

    @Test
    fun `workspace creation and listing are isolated per user`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val createResp = client.post("/workspaces") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(CreateWorkspaceRequest("Alice WS")))
        }
        assertEquals(HttpStatusCode.Created, createResp.status)
        val created = h.json.decodeFromString<WorkspaceResponse>(createResp.bodyAsText())
        assertEquals("Alice WS", created.name)

        val aliceList = h.json.decodeFromString<List<WorkspaceResponse>>(
            client.get("/workspaces") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertEquals(1, aliceList.size)

        val bobList = h.json.decodeFromString<List<WorkspaceResponse>>(
            client.get("/workspaces") { with(h) { bearer("bob") } }.bodyAsText()
        )
        assertTrue(bobList.isEmpty())

        val blankWs = client.post("/workspaces") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(CreateWorkspaceRequest("   ")))
        }
        assertEquals(HttpStatusCode.BadRequest, blankWs.status)
    }

    @Test
    fun `notes lifecycle - register, list, soft-delete, and restore same path`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val ws = h.json.decodeFromString<WorkspaceResponse>(
            client.post("/workspaces") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(CreateWorkspaceRequest("WS")))
            }.bodyAsText()
        )

        val reg1 = h.json.decodeFromString<RegisterNoteResponse>(
            client.post("/workspaces/${ws.id}/notes") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(RegisterNoteRequest("notes/todo.md")))
            }.bodyAsText()
        )

        val delResp = client.delete("/notes/${reg1.noteId}") { with(h) { bearer("alice") } }
        assertEquals(HttpStatusCode.NoContent, delResp.status)

        val listedDeleted = h.json.decodeFromString<List<NoteListItem>>(
            client.get("/workspaces/${ws.id}/notes") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertEquals(1, listedDeleted.size)
        assertTrue(listedDeleted.first().deleted)

        val reg2 = h.json.decodeFromString<RegisterNoteResponse>(
            client.post("/workspaces/${ws.id}/notes") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(RegisterNoteRequest("notes/todo.md")))
            }.bodyAsText()
        )
        assertEquals(reg1.noteId, reg2.noteId)

        val listedRestored = h.json.decodeFromString<List<NoteListItem>>(
            client.get("/workspaces/${ws.id}/notes") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertFalse(listedRestored.first().deleted)
    }

    @Test
    fun `invalid UUID returns 400 and non-member returns 403`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val badWs = client.get("/workspaces/bad-uuid/notes") { with(h) { bearer("alice") } }
        assertEquals(HttpStatusCode.BadRequest, badWs.status)

        val ws = h.json.decodeFromString<WorkspaceResponse>(
            client.post("/workspaces") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(CreateWorkspaceRequest("Private")))
            }.bodyAsText()
        )

        val forbidden = client.get("/workspaces/${ws.id}/notes") { with(h) { bearer("bob") } }
        assertEquals(HttpStatusCode.Forbidden, forbidden.status)
    }

    @Test
    fun `note key put, get, and share with workspace member validation`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val ws = h.json.decodeFromString<WorkspaceResponse>(
            client.post("/workspaces") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(CreateWorkspaceRequest("Shared")))
            }.bodyAsText()
        )
        val note = h.json.decodeFromString<RegisterNoteResponse>(
            client.post("/workspaces/${ws.id}/notes") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(RegisterNoteRequest("note.md")))
            }.bodyAsText()
        )

        val b64Key = Base64.getEncoder().encodeToString("wrapped-key".toByteArray())
        val putKey = client.put("/notes/${note.noteId}/key") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(NoteKeyRequest(b64Key)))
        }
        assertEquals(HttpStatusCode.NoContent, putKey.status)

        val getKey = h.json.decodeFromString<NoteKeyResponse>(
            client.get("/notes/${note.noteId}/key") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertEquals(b64Key, getKey.encryptedKey)

        // Unknown user -> 404
        val shareUnknown = client.post("/notes/${note.noteId}/share") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(ShareNoteRequest(UUID.randomUUID().toString(), b64Key)))
        }
        assertEquals(HttpStatusCode.NotFound, shareUnknown.status)

        // Existing user who is NOT a workspace member -> 400
        val bob = h.users.findOrCreateByOidcSub("bob")
        val shareNonMember = client.post("/notes/${note.noteId}/share") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(ShareNoteRequest(bob.id.toString(), b64Key)))
        }
        assertEquals(HttpStatusCode.BadRequest, shareNonMember.status)

        // Add bob as member -> 204 and bob can fetch the shared key
        h.workspaces.addMember(UUID.fromString(ws.id), bob.id)
        val shareOk = client.post("/notes/${note.noteId}/share") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(ShareNoteRequest(bob.id.toString(), b64Key)))
        }
        assertEquals(HttpStatusCode.NoContent, shareOk.status)

        val bobKey = client.get("/notes/${note.noteId}/key") { with(h) { bearer("bob") } }
        assertEquals(HttpStatusCode.OK, bobKey.status)
    }
}
