package org.twonote.config

/**
 * Centralized server configuration loaded from process environment variables
 * or JVM system properties (set by `loadDotEnv()`).
 *
 * Environment variables always take precedence over JVM system properties.
 */
data class ServerConfig(
    val host: String,
    val port: Int,
    val db: DbConfig,
    val oidc: OidcConfig,
    val s3: S3Config,
) {
    data class DbConfig(
        val url: String,
        val user: String,
        val password: String,
        val poolSize: Int,
    )

    data class OidcConfig(
        val issuer: String,
        val externalIssuer: String,
        val clientId: String,
        val scopes: List<String>,
    )

    data class S3Config(
        val bucket: String,
        val endpoint: String,
        val externalEndpoint: String,
        val accessKey: String,
        val secretKey: String,
    )

    companion object {
        private fun env(key: String, default: String): String =
            System.getenv(key) ?: System.getProperty(key) ?: default

        /**
         * Reads configuration from environment variables and JVM system properties,
         * falling back to local development defaults.
         */
        fun fromEnvironment(): ServerConfig {
            val oidcIssuer = env("OIDC_ISSUER", "http://localhost:9400/default")
            val s3Endpoint = env("S3_ENDPOINT", "http://localhost:3900")
            return ServerConfig(
                host = env("SERVER_HOST", "0.0.0.0"),
                port = env("SERVER_PORT", "8081").toIntOrNull() ?: 8081,
                db = DbConfig(
                    url = env("DB_URL", "jdbc:postgresql://localhost:5432/twonote"),
                    user = env("DB_USER", "twonote"),
                    password = env("DB_PASSWORD", "twonote"),
                    poolSize = env("DB_POOL_SIZE", "10").toIntOrNull() ?: 10,
                ),
                oidc = OidcConfig(
                    issuer = oidcIssuer,
                    externalIssuer = env("OIDC_EXTERNAL_ISSUER", oidcIssuer),
                    clientId = env("OIDC_CLIENT_ID", "twonote-dev"),
                    scopes = env("OIDC_SCOPES", "openid,profile,email")
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() },
                ),
                s3 = S3Config(
                    bucket = env("S3_BUCKET", "twonote"),
                    endpoint = s3Endpoint,
                    externalEndpoint = env("S3_EXTERNAL_ENDPOINT", s3Endpoint),
                    accessKey = env("S3_ACCESS_KEY", "twonote-access-key"),
                    secretKey = env("S3_SECRET_KEY", "twonote-secret-key"),
                ),
            )
        }
    }
}
