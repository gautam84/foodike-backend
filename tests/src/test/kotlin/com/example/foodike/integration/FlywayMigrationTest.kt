package com.example.foodike.integration

import com.example.foodike.persistence.DatabaseConfig
import com.example.foodike.persistence.DatabaseFactory
import com.example.foodike.persistence.runMigrations
import com.example.foodike.plugins.AllTables
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.Assume.assumeTrue
import org.testcontainers.DockerClientFactory
import org.testcontainers.postgresql.PostgreSQLContainer
import javax.sql.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FlywayMigrationTest {

    @Test
    fun migratesH2AndMatchesExposed() {
        val dataSource = h2DataSource()
        runMigrations(dataSource)
        assertSchemaMatchesExposed(dataSource)
    }

    @Test
    fun migratesPostgresAndMatchesExposed() {
        // Prefer an explicitly provided server (local runs), otherwise a throwaway container.
        val explicitUrl = System.getenv("FOODIKE_TEST_PG_URL")
        if (explicitUrl != null) {
            val dataSource =
                dataSource(
                    explicitUrl,
                    "org.postgresql.Driver",
                    System.getenv("FOODIKE_TEST_PG_USER") ?: "postgres",
                    System.getenv("FOODIKE_TEST_PG_PASSWORD") ?: ""
                )
            runMigrations(dataSource)
            assertSchemaMatchesExposed(dataSource)
            return
        }
        assumeTrue("Docker unavailable; skipping PostgreSQL migration test", dockerAvailable())
        PostgreSQLContainer("postgres:16-alpine").use { container ->
            container.start()
            val dataSource =
                dataSource(container.jdbcUrl, "org.postgresql.Driver", container.username, container.password)
            runMigrations(dataSource)
            assertSchemaMatchesExposed(dataSource)
        }
    }

    @Test
    fun baselinesExistingSchema() {
        val dataSource = h2DataSource()
        val database = Database.connect(dataSource)
        // A pre-Flyway database holds exactly the V1 schema (what SchemaUtils created back then), applied
        // outside Flyway. Baselining must accept it and later migrations must still apply on top.
        val v1 = checkNotNull(javaClass.classLoader.getResource("db/migration/V1__baseline.sql")).readText()
        transaction(database) {
            v1.lines().filterNot { it.trimStart().startsWith("--") }.joinToString("\n")
                .split(';').map(String::trim).filter(String::isNotEmpty)
                .forEach { statement -> exec(statement) }
        }

        runMigrations(dataSource)

        val baselineRows = transaction(database) {
            TransactionManager.current().exec(
                """SELECT COUNT(*) FROM "flyway_schema_history" WHERE "type" = 'BASELINE'""",
            ) { rs ->
                rs.next()
                rs.getInt(1)
            } ?: 0
        }
        assertEquals(1, baselineRows)
        assertSchemaMatchesExposed(dataSource)
    }

    private fun assertSchemaMatchesExposed(dataSource: DataSource) {
        val database = Database.connect(dataSource)
        val pending = transaction(database) {
            SchemaUtils.statementsRequiredToActualizeScheme(*AllTables.toTypedArray())
        }
        assertTrue(pending.isEmpty(), "Migrations drifted from Exposed definitions:\n${pending.joinToString("\n")}")
    }

    private fun h2DataSource(): DataSource = dataSource(
        "jdbc:h2:mem:${uniqueId("flyway")};MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "org.h2.Driver",
        "sa",
        "",
    )

    private fun dataSource(url: String, driver: String, user: String, password: String): DataSource =
        DatabaseFactory.createDataSource(DatabaseConfig(url, driver, user, password, maximumPoolSize = 2))

    private fun dockerAvailable(): Boolean = runCatching {
        DockerClientFactory.instance().isDockerAvailable
    }.getOrDefault(false)
}
