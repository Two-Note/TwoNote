package org.twonote


import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.twonote.auth.OidcService
import org.twonote.config.ServerConfig
import org.twonote.db.DatabaseFactory
import org.twonote.plugins.configureHTTP
import org.twonote.plugins.configureSecurity
import org.twonote.plugins.configureSerialization
import org.twonote.plugins.configureStatusPages
import org.twonote.repositories.SyncRepositories
import org.twonote.routes.authRoutes
import org.twonote.routes.noteRoutes
import org.twonote.routes.noteUpdateRoutes
import org.twonote.routes.snapshotRoutes
import org.twonote.routes.syncUserKeyRoutes
import org.twonote.routes.userRoutes
import org.twonote.routes.workspaceFileRoutes
import org.twonote.routes.workspaceRoutes
import org.twonote.s3.GarageS3Client

/**
 * Application entry point.
 *
 * Loads `.env` overrides, reads [ServerConfig], and starts an embedded [Netty] server
 * delegating all setup to [Application.module].
 */
fun main() {
    loadDotEnv()
    val config = ServerConfig.fromEnvironment()
    embeddedServer(Netty, port = config.port, host = config.host, module = Application::module)
        .start(wait = true)
}

/**
 * Loads environment files and injects any keys not already present as real
 * environment variables into JVM system properties.  Loading order:
 *
 * 1. `docker/garage.generated.env` — Garage-generated S3 credentials written by
 *    the `garage-init` container on first run.  Loaded first so they take
 *    precedence over the placeholder values in `.env`.
 * 2. `docker/.env` — all other configuration (database, OIDC, ports, …).
 *
 * Real environment variables always win: a key already set in the process
 * environment is never overwritten by either file.
 */
private fun loadDotEnv() {
    // Generated Garage credentials take precedence over .env placeholders.
    listOf("docker/garage.generated.env", "../docker/garage.generated.env")
        .map { java.io.File(it) }
        .firstOrNull { it.exists() }
        ?.let { loadEnvFile(it) }

    listOf("docker/.env", "../docker/.env")
        .map { java.io.File(it) }
        .firstOrNull { it.exists() }
        ?.let { loadEnvFile(it) }
}

/**
 * Reads [file] line by line, parsing `KEY=value` pairs, and injects each key
 * into JVM system properties unless it is already set as a real environment
 * variable or system property.
 */
private fun loadEnvFile(file: java.io.File) {
    var loaded = 0
    file.readLines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
        .forEach { line ->
            val key   = line.substringBefore("=").trim()
            val value = line.substringAfter("=").substringBefore(" #").trim()
            if (System.getenv(key) == null && System.getProperty(key) == null) {
                System.setProperty(key, value)
                loaded++
            }
        }
    if (loaded > 0) org.slf4j.LoggerFactory.getLogger("Environment").info("Loaded $loaded key(s) from ${file.canonicalPath}")
}

/**
 * Ktor application module – the single wiring point for the entire server.
 *
 * Responsibilities:
 * 1. Read OIDC configuration from environment variables.
 * 2. Fetch the OIDC discovery document via [OidcService].
 * 3. Install Ktor plugins ([configureSerialization], [configureHTTP], [configureSecurity]).
 * 4. Register all route handlers ([authRoutes], [userRoutes]).
 *
 * ### Environment variables
 * | Variable               | Default                                       | Description                                                                 |
 * |------------------------|-----------------------------------------------|-----------------------------------------------------------------------------|
 * | `SERVER_HOST`          | `0.0.0.0`                                     | Interface the server binds to                                               |
 * | `SERVER_PORT`          | `8081`                                        | Port the server listens on                                                  |
 * | `OIDC_ISSUER`          | `http://localhost:9400`                       | Internal base URL used by the backend to reach the OIDC provider            |
 * | `OIDC_EXTERNAL_ISSUER` | *(same as `OIDC_ISSUER`)*                     | Public base URL the browser uses; replaces the internal URL in `/auth/config` responses |
 * | `OIDC_CLIENT_ID`       | `twonote-dev`                                 | Registered OAuth 2.0 client ID                                              |
 * | `OIDC_SCOPES`          | `openid,profile,email`                        | Comma-separated list of scopes                                              |
 */
fun Application.module() {
    val config = ServerConfig.fromEnvironment()

    // ── Database & Storage ─────────────────────────────────────────────────
    DatabaseFactory.init(config.db)
    val repos = SyncRepositories.exposed()
    val s3    = GarageS3Client(config.s3)

    // ── OIDC Discovery ─────────────────────────────────────────────────────
    val oidcIssuer         = config.oidc.issuer
    val oidcExternalIssuer = config.oidc.externalIssuer
    val oidcClientId       = config.oidc.clientId
    val oidcScopes         = config.oidc.scopes

    val oidcService = OidcService(oidcIssuer)
    val discovery   = oidcService.discovery

    // Rewrite all browser-facing URLs so they use the public (external) issuer
    // base instead of the internal Docker hostname.  The backend still uses the
    // original `discovery` for its own outbound calls (token exchange, JWKS, …).
    val publicDiscovery = if (oidcExternalIssuer == oidcIssuer) discovery else {
        fun String.rebase() = replace(oidcIssuer, oidcExternalIssuer)
        discovery.copy(
            issuer = discovery.issuer.rebase(),
            authorizationEndpoint = discovery.authorizationEndpoint.rebase(),
            tokenEndpoint = discovery.tokenEndpoint.rebase(),
            userinfoEndpoint = discovery.userinfoEndpoint.rebase(),
            jwksUri = discovery.jwksUri.rebase(),
            endSessionEndpoint = discovery.endSessionEndpoint?.rebase(),
            registrationEndpoint = discovery.registrationEndpoint?.rebase(),
        )
    }

    log.info("OIDC discovery loaded from $oidcIssuer (external: $oidcExternalIssuer)")
    log.info("  authorization_endpoint = ${publicDiscovery.authorizationEndpoint}")
    log.info("  token_endpoint         = ${publicDiscovery.tokenEndpoint}")
    log.info("  jwks_uri               = ${discovery.jwksUri}")
    log.info("  userinfo_endpoint      = ${publicDiscovery.userinfoEndpoint}")

    // ── Plugins ────────────────────────────────────────────────────────────
    configureSerialization()
    configureHTTP()
    configureSecurity(
        jwksUri = discovery.jwksUri,
        issuer = publicDiscovery.issuer,
    )
    configureStatusPages()

    // ── Routing ────────────────────────────────────────────────────────────
    routing {
        get("/") { call.respondText("Server is running!") }

        authRoutes(
            publicDiscovery = publicDiscovery,
            clientId        = oidcClientId,
            scopes          = oidcScopes,
        )

        userRoutes()
        syncUserKeyRoutes(repos.users, repos.userKeys)
        workspaceRoutes(repos.users, repos.workspaces)
        noteRoutes(repos.users, repos.workspaces, repos.notes, repos.noteKeys)
        noteUpdateRoutes(repos.users, repos.notes, repos.noteKeys, repos.noteUpdates)
        snapshotRoutes(repos.users, repos.notes, repos.noteSnapshots, s3)
        workspaceFileRoutes(repos.users, repos.workspaces, repos.workspaceKeys, repos.workspaceFiles, s3)
    }
}
