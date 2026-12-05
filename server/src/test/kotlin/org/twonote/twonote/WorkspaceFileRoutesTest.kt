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
import org.twonote.sync.api.PrepareWorkspaceFileResponse
import org.twonote.sync.api.WorkspaceFileItem
import org.twonote.sync.api.WorkspaceKeyRequest
import org.twonote.sync.api.WorkspaceKeyResponse
import org.twonote.sync.api.WorkspaceResponse
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WorkspaceFileRoutesTest {

    @Test
    fun `workspace key put and get roundtrip`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val ws = h.json.decodeFromString<WorkspaceResponse>(
            client.post("/workspaces") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(CreateWorkspaceRequest("WS")))
            }.bodyAsText()
        )

        val missing = client.get("/workspaces/${ws.id}/key") { with(h) { bearer("alice") } }
        assertEquals(HttpStatusCode.NotFound, missing.status)

        val encKey = Base64.getEncoder().encodeToString("ws-key".toByteArray())
        val putResp = client.put("/workspaces/${ws.id}/key") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(WorkspaceKeyRequest(encKey)))
        }
        assertEquals(HttpStatusCode.NoContent, putResp.status)

        val getResp = h.json.decodeFromString<WorkspaceKeyResponse>(
            client.get("/workspaces/${ws.id}/key") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertEquals(encKey, getResp.encryptedKey)
    }

    @Test
    fun `workspace files prepare, overwrite hash, list, and delete`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val ws = h.json.decodeFromString<WorkspaceResponse>(
            client.post("/workspaces") {
                with(h) { bearer("alice") }
                contentType(ContentType.Application.Json)
                setBody(h.json.encodeToString(CreateWorkspaceRequest("Files")))
            }.bodyAsText()
        )

        val p1 = h.json.decodeFromString<PrepareWorkspaceFileResponse>(
            client.post("/workspaces/${ws.id}/files/prepare?path=assets/img.png&hash=hash1") {
                with(h) { bearer("alice") }
            }.bodyAsText()
        )
        val p2 = h.json.decodeFromString<PrepareWorkspaceFileResponse>(
            client.post("/workspaces/${ws.id}/files/prepare?path=assets/img.png&hash=hash2") {
                with(h) { bearer("alice") }
            }.bodyAsText()
        )
        assertEquals(p1.fileId, p2.fileId)

        val listed = h.json.decodeFromString<List<WorkspaceFileItem>>(
            client.get("/workspaces/${ws.id}/files") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertEquals(1, listed.size)
        assertEquals("hash2", listed.first().contentHash)
        assertTrue(listed.first().presignedGetUrl.startsWith("https://s3.test/get/"))

        val del = client.delete("/workspaces/${ws.id}/files/${p1.fileId}") {
            with(h) { bearer("alice") }
        }
        assertEquals(HttpStatusCode.NoContent, del.status)

        val afterDel = h.json.decodeFromString<List<WorkspaceFileItem>>(
            client.get("/workspaces/${ws.id}/files") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertTrue(afterDel.isEmpty())
        assertEquals(1, h.s3.deletedKeys.size)
        assertTrue(h.s3.deletedKeys.first().endsWith("/files/${p1.fileId}.enc"))
    }
}
