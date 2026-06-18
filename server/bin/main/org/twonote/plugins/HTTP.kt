package org.twonote.plugins

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.cors.routing.*

/**
 * Installs Ktor's [CORS] plugin with permissive settings suitable for local development.
 *
 * **⚠ Production note:** `anyHost()` allows requests from every origin.
 * Before deploying to production, replace it with an explicit allow-list:
 * ```kotlin
 * allowHost("app.twonote.org", schemes = listOf("https"))
 * ```
 */
fun Application.configureHTTP() {
    install(CORS) {
        anyHost() // TODO: Replace with explicit allow-list before production deployment
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowMethod(HttpMethod.Options)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Get)
    }
}
