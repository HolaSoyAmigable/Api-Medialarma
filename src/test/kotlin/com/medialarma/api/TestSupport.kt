package com.medialarma.api

import com.medialarma.api.config.DatabaseConfig
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.Route
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Configuración completa para pruebas: así no se depende de application.yaml ni del entorno. */
fun testConfig(database: DatabaseConfig) = MapApplicationConfig(
    "medialarma.database.url" to database.url,
    "medialarma.database.user" to database.user,
    "medialarma.database.password" to database.password,
    "medialarma.jwt.secret" to "test-secret-test-secret-test-secret-123",
    "medialarma.jwt.issuer" to "test-issuer",
    "medialarma.jwt.audience" to "test-audience",
)

/**
 * Arranca la aplicación real contra una base de datos PostgreSQL de prueba (por defecto, una nueva
 * y vacía) y permite añadir rutas extra que solo existen en la prueba.
 */
fun ApplicationTestBuilder.setupApp(
    databaseConfig: DatabaseConfig = TestPostgres.newDatabaseConfig(),
    extraRoutes: Route.() -> Unit = {},
) {
    environment { config = testConfig(databaseConfig) }
    application {
        module()
        routing { extraRoutes() }
    }
}

/** Extrae el objeto "error" de una respuesta de error. */
fun errorObject(body: String): JsonObject =
    Json.parseToJsonElement(body).jsonObject.getValue("error").jsonObject