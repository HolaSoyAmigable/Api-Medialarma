package com.medialarma.api

import com.medialarma.api.config.DatabaseConfig
import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.DriverManager
import java.util.UUID

/**
 * Contenedor de PostgreSQL compartido por todas las pruebas (se arranca una sola vez, al primer uso).
 * Cada prueba obtiene su propia base de datos vacía, así no se afectan entre sí.
 */
object TestPostgres {

    private const val IMAGE = "postgres:16-alpine"

    private val shared: PostgreSQLContainer by lazy { newContainer() }

    /** Arranca un contenedor nuevo. Útil para pruebas que necesitan detenerlo (p. ej. el 503 de /health). */
    fun newContainer(): PostgreSQLContainer = PostgreSQLContainer(IMAGE).also { it.start() }

    /** Crea una base de datos vacía en el contenedor compartido y devuelve cómo conectarse a ella. */
    fun newDatabaseConfig(): DatabaseConfig = newDatabaseConfig(shared)

    /** Igual, pero sobre un contenedor concreto. */
    fun newDatabaseConfig(container: PostgreSQLContainer): DatabaseConfig {
        val name = "test_" + UUID.randomUUID().toString().replace("-", "")
        DriverManager.getConnection(container.jdbcUrl, container.username, container.password).use { connection ->
            connection.createStatement().use { it.execute("CREATE DATABASE $name") }
        }
        return DatabaseConfig(
            url = "jdbc:postgresql://${container.host}:${container.getMappedPort(5432)}/$name",
            user = container.username,
            password = container.password,
        )
    }
}