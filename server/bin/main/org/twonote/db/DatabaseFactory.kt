package org.twonote.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.sql.Database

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

    fun init() {
        val ds = buildDataSource()
        runMigrations(ds)
        Database.connect(ds)
    }

    private fun buildDataSource(): HikariDataSource {
        val config = HikariConfig().apply {
            jdbcUrl         = System.getenv("DB_URL")       ?: "jdbc:postgresql://localhost:5432/twonote"
            username        = System.getenv("DB_USER")      ?: "twonote"
            password        = System.getenv("DB_PASSWORD")  ?: "twonote"
            maximumPoolSize = System.getenv("DB_POOL_SIZE")?.toIntOrNull() ?: 10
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
