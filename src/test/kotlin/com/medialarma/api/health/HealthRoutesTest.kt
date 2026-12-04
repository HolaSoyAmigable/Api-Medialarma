package com.medialarma.api.health

import com.medialarma.api.TestPostgres
import com.medialarma.api.setupApp
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class HealthRoutesTest {

    @Test
    fun `health responde 200 con status ok y X-Request-Id`() = testApplication {
        setupApp()

        val response = client.get("/api/v1/health")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"status":"ok"}""", response.bodyAsText())
        assertNotNull(response.headers["X-Request-Id"])
    }

    @Test
    fun `health responde 503 si PostgreSQL se detiene`() = testApplication {
        // Contenedor propio: detener el compartido rompería las demás pruebas.
        val container = TestPostgres.newContainer()
        try {
            setupApp(TestPostgres.newDatabaseConfig(container))

            assertEquals(HttpStatusCode.OK, client.get("/api/v1/health").status)

            container.stop()

            val response = client.get("/api/v1/health")
            assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
            assertEquals("""{"status":"unavailable"}""", response.bodyAsText())
        } finally {
            container.stop()
        }
    }
}