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
import org.twonote.sync.api.PublicKeyResponse
import org.twonote.sync.api.UploadKeysRequest
import org.twonote.sync.api.UserKeysResponse
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncUserKeyRoutesTest {

    private fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray())

    private fun sampleUpload(tag: String = "v1") = UploadKeysRequest(
        publicKey = b64("pub-$tag"),
        encryptedPrivateKey = b64("priv-$tag"),
        kdfSalt = b64("salt-$tag"),
        kdfIterations = 600_000,
        recoveryEncryptedPrivateKey = b64("rec-$tag"),
        recoveryKdfSalt = b64("recsalt-$tag"),
    )

    @Test
    fun `GET user keys returns 404 before setup`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val resp = client.get("/user/keys") { with(h) { bearer("alice") } }
        assertEquals(HttpStatusCode.NotFound, resp.status)
    }

    @Test
    fun `POST user keys creates keys and GET returns them`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val req = sampleUpload("v1")
        val postResp = client.post("/user/keys") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(req))
        }
        assertEquals(HttpStatusCode.Created, postResp.status)

        val getResp = client.get("/user/keys") { with(h) { bearer("alice") } }
        assertEquals(HttpStatusCode.OK, getResp.status)
        val body = h.json.decodeFromString<UserKeysResponse>(getResp.bodyAsText())
        assertEquals(req.publicKey, body.publicKey)
        assertEquals(req.encryptedPrivateKey, body.encryptedPrivateKey)
        assertEquals(600_000, body.kdfIterations)
    }

    @Test
    fun `POST user keys twice returns 409 Conflict`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val payload = h.json.encodeToString(sampleUpload("v1"))
        client.post("/user/keys") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        val second = client.post("/user/keys") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        assertEquals(HttpStatusCode.Conflict, second.status)
    }

    @Test
    fun `PUT user keys returns 404 when not initialized and 204 after POST`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val missing = client.put("/user/keys") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(sampleUpload("v2")))
        }
        assertEquals(HttpStatusCode.NotFound, missing.status)

        client.post("/user/keys") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(sampleUpload("v1")))
        }

        val updated = client.put("/user/keys") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(sampleUpload("v2")))
        }
        assertEquals(HttpStatusCode.NoContent, updated.status)

        val fetched = h.json.decodeFromString<UserKeysResponse>(
            client.get("/user/keys") { with(h) { bearer("alice") } }.bodyAsText()
        )
        assertEquals(b64("pub-v2"), fetched.publicKey)
    }

    @Test
    fun `GET pubkey returns 400 on invalid UUID and 200 for existing user`() = testApplication {
        val h = SyncTestHarness()
        application { with(h) { installSyncTestApp() } }

        val badUuid = client.get("/users/not-a-uuid/pubkey") { with(h) { bearer("bob") } }
        assertEquals(HttpStatusCode.BadRequest, badUuid.status)

        val alice = h.users.findOrCreateByOidcSub("alice")
        client.post("/user/keys") {
            with(h) { bearer("alice") }
            contentType(ContentType.Application.Json)
            setBody(h.json.encodeToString(sampleUpload("alice")))
        }

        val ok = client.get("/users/${alice.id}/pubkey") { with(h) { bearer("bob") } }
        assertEquals(HttpStatusCode.OK, ok.status)
        val pub = h.json.decodeFromString<PublicKeyResponse>(ok.bodyAsText())
        assertEquals(b64("pub-alice"), pub.publicKey)

        val missing = client.get("/users/${UUID.randomUUID()}/pubkey") { with(h) { bearer("bob") } }
        assertEquals(HttpStatusCode.NotFound, missing.status)
    }
}
