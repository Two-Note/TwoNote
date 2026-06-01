package org.twonote.twonote

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import org.twonote.models.ApiError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StatusPagesTest {

    @Test
    fun `unknown route should return 404`() = testApplication {
        application { installErrorHandling() }
        val response = client.get("/nonexistent")
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `unknown route should return an ApiError body with NOT_FOUND code`() = testApplication {
        application { installErrorHandling() }
        val response = client.get("/nonexistent")
        val body = response.bodyAsText()
        val error = Json.decodeFromString<ApiError>(body)
        assertEquals(404, error.status)
        assertEquals("NOT_FOUND", error.code)
    }

    @Test
    fun `unhandled exception should return 500`() = testApplication {
        application {
            installErrorHandling()
            routing {
                get("/error") { error("test error") }
            }
        }
        val response = client.get("/error")
        assertEquals(HttpStatusCode.InternalServerError, response.status)
    }

    @Test
    fun `unhandled exception should return an ApiError body with INTERNAL_SERVER_ERROR code`() = testApplication {
        application {
            installErrorHandling()
            routing {
                get("/error") { error("test error") }
            }
        }
        val response = client.get("/error")
        val body = response.bodyAsText()
        val error = Json.decodeFromString<ApiError>(body)
        assertEquals(500, error.status)
        assertEquals("INTERNAL_SERVER_ERROR", error.code)
        assertTrue(error.message.contains("test error"))
    }

    @Test
    fun `different error types should each be handled independently`() = testApplication {
        application {
            installErrorHandling()
            routing {
                get("/error") { error("test error") }
            }
        }
        val notFound = client.get("/nonexistent")
        val serverError = client.get("/error")

        assertEquals(HttpStatusCode.NotFound, notFound.status)
        assertEquals(HttpStatusCode.InternalServerError, serverError.status)
    }

    private fun Application.installErrorHandling() {
        install(ContentNegotiation) { json(Json { prettyPrint = true }) }
        install(StatusPages) {
            status(HttpStatusCode.NotFound) { call, _ ->
                call.respond(
                    HttpStatusCode.NotFound,
                    ApiError(status = 404, code = "NOT_FOUND", message = "The requested resource was not found.")
                )
            }
            status(HttpStatusCode.Forbidden) { call, _ ->
                call.respond(
                    HttpStatusCode.Forbidden,
                    ApiError(status = 403, code = "FORBIDDEN", message = "Forbidden")
                )
            }
            exception<Throwable> { call, cause ->
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiError(status = 500, code = "INTERNAL_SERVER_ERROR", message = cause.message ?: "Unknown error")
                )
            }
        }
        routing {
            get("/") { call.respondText("OK") }
        }
    }
}
