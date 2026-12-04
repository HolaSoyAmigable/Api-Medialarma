package com.medialarma.api.common

import com.medialarma.api.errorObject
import com.medialarma.api.setupApp
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.testing.testApplication
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@Serializable
private data class EchoRequest(val name: String)

private fun Route.testRoutes() {
    get("/test/not-found") { throw AppException.NotFound("Medicamento") }
    get("/test/validation") {
        throw AppException.Validation(listOf(FieldIssue("name", "Debe tener entre 1 y 100 caracteres")))
    }
    get("/test/boom") { error("detalle secreto") }
    post("/test/echo") { call.respond(call.receive<EchoRequest>()) }
}

class ErrorHandlingTest {

    @Test
    fun `AppException NotFound produce 404 con formato uniforme y sin details`() = testApplication {
        setupApp { testRoutes() }

        val response = client.get("/test/not-found")
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("NOT_FOUND", error.getValue("code").jsonPrimitive.content)
        assertEquals("Medicamento no encontrado", error.getValue("message").jsonPrimitive.content)
        assertNull(error["details"])
        assertEquals(response.headers["X-Request-Id"], error.getValue("requestId").jsonPrimitive.content)
    }

    @Test
    fun `AppException Validation produce 400 con details`() = testApplication {
        setupApp { testRoutes() }

        val response = client.get("/test/validation")
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.getValue("code").jsonPrimitive.content)
        assertEquals(1, error.getValue("details").jsonArray.size)
    }

    @Test
    fun `ruta inexistente produce 404 NOT_FOUND con formato uniforme`() = testApplication {
        setupApp()

        val response = client.get("/api/v1/no-existe")
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("NOT_FOUND", error.getValue("code").jsonPrimitive.content)
        assertNotNull(error["requestId"])
    }

    @Test
    fun `error inesperado produce 500 sin exponer detalles internos`() = testApplication {
        setupApp { testRoutes() }

        val response = client.get("/test/boom")
        val body = response.bodyAsText()

        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertEquals("INTERNAL_ERROR", errorObject(body).getValue("code").jsonPrimitive.content)
        assertFalse(body.contains("detalle secreto"))
    }

    @Test
    fun `JSON malformado produce 400 MALFORMED_REQUEST`() = testApplication {
        setupApp { testRoutes() }

        val response = client.post("/test/echo") {
            contentType(ContentType.Application.Json)
            setBody("{esto no es json")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("MALFORMED_REQUEST", errorObject(response.bodyAsText()).getValue("code").jsonPrimitive.content)
    }

    @Test
    fun `Content-Type distinto de JSON produce 415`() = testApplication {
        setupApp { testRoutes() }

        val response = client.post("/test/echo") {
            contentType(ContentType.Text.Plain)
            setBody("hola")
        }

        assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
    }
}