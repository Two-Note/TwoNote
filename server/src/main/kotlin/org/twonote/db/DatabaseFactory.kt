package org.twonote.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.sql.Database
import org.twonote.config.ServerConfig

/**
 * Initialises the database connection pool and runs Flyway migrations.
 *
 * Call [init] once on application startup — before any route handlers run.
 * Flyway owns all DDL; [org.jetbrains.exposed.sql.SchemaUtils] must never be
 * called in production code.
 *
 * ### Environment variables
 * | Variable      | Default                                        |
 * |---------------|------------------------------------------------|
 * | `DB_URL`      | `jdbc:postgresql://localhost:5432/twonote`     |
 * | `DB_USER`     | `twonote`                                      |
 * | `DB_PASSWORD` | `twonote`                                      |
 * | `DB_POOL_SIZE`| `10`                                           |
 */
object DatabaseFactory {

    fun init(config: ServerConfig.DbConfig = ServerConfig.fromEnvironment().db) {
        val ds = buildDataSource(config)
        runMigrations(ds)
        Database.connect(ds)
    }

    private fun buildDataSource(dbConfig: ServerConfig.DbConfig): HikariDataSource {
        val config = HikariConfig().apply {
            jdbcUrl         = dbConfig.url
            username        = dbConfig.user
            password        = dbConfig.password
            maximumPoolSize = dbConfig.poolSize
            driverClassName = "org.postgresql.Driver"
            isAutoCommit    = false
            transactionIsolation = "TRANSACTION_REPEATABLE_READ"
            validate()
        }
        return HikariDataSource(config)
    }

    private fun runMigrations(ds: HikariDataSource) {
        Flyway.configure()
            .dataSource(ds)
            .locations("classpath:db/migration")
            .load()
            .migrate()
    }
}
