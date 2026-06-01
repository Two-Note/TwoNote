package org.twonote.plugins

import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import kotlinx.serialization.json.Json

/**
 * Installs Ktor's [ContentNegotiation] plugin with Kotlinx JSON serialization.
 */
fun Application.configureSerialization() {
    install(ContentNegotiation) {
        json(Json {
            prettyPrint = System.getProperty("io.ktor.development")?.toBoolean() == true
            encodeDefaults = true
        })
    }
}
