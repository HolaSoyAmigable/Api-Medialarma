package com.medialarma.api.common

import com.medialarma.api.API
import com.medialarma.api.accessToken
import com.medialarma.api.errorObject
import com.medialarma.api.json
import com.medialarma.api.jsonOf
import com.medialarma.api.refreshToken
import com.medialarma.api.registerUser
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.routing.get
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * Contrato 6.8: toda respuesta lleva X-Request-Id, Cache-Control: no-store y X-Content-Type-Options: nosniff.
 * Además, las respuestas con cuerpo JSON declaran Content-Type: application/json; charset=utf-8 (contrato 6.1).
 */
class SecurityHeadersTest {

    /** Comprueba las tres cabeceras (y que no vengan repetidas) y, si [jsonBody], el Content-Type. */
    private fun HttpResponse.assertSecurityHeaders(jsonBody: Boolean = true) {
        assertEquals(listOf("no-store"), headers.getAll(HttpHeaders.CacheControl), "Cache-Control")
        assertEquals(listOf("nosniff"), headers.getAll("X-Content-Type-Options"), "X-Content-Type-Options")
        assertNotNull(headers[HttpHeaders.XRequestId], "X-Request-Id")
        if (jsonBody) {
            assertEquals(
                "application/json; charset=utf-8",
                headers[HttpHeaders.ContentType]?.lowercase(),
                "Content-Type",
            )
        }
    }

    @Test
    fun `health responde 200 con las cabeceras de seguridad`() = testApplication {
        setupApp()
        val response = client.sendJson(HttpMethod.Get, "/health")
        assertEquals(HttpStatusCode.OK, response.status)
        response.assertSecurityHeaders()
    }

    @Test
    fun `las respuestas 201 y 200 con cuerpo llevan las cabeceras y el charset`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val created = client.sendJson(
            HttpMethod.Post,
            "/auth/register",
            jsonOf("email" to "otra@example.com", "password" to "UnaClaveSegura123", "displayName" to "Otra"),
        )
        assertEquals(HttpStatusCode.Created, created.status)
        created.assertSecurityHeaders()

        val profile = client.sendJson(HttpMethod.Get, "/users/me", accessToken = token)
        assertEquals(HttpStatusCode.OK, profile.status)
        profile.assertSecurityHeaders()
    }

    @Test
    fun `una respuesta 204 sin cuerpo tambien lleva las cabeceras`() = testApplication {
        setupApp()
        val refreshToken = client.registerUser().refreshToken()

        val response = client.sendJson(HttpMethod.Post, "/auth/logout", jsonOf("refreshToken" to refreshToken))
        assertEquals(HttpStatusCode.NoContent, response.status)
        response.assertSecurityHeaders(jsonBody = false)
    }

    @Test
    fun `un 400 por JSON malformado lleva las cabeceras`() = testApplication {
        setupApp()
        val response = client.sendJson(HttpMethod.Post, "/auth/login", "{")
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("MALFORMED_REQUEST", errorObject(response.bodyAsText()).str("code"))
        response.assertSecurityHeaders()
    }

    @Test
    fun `un 400 de validacion lleva las cabeceras`() = testApplication {
        setupApp()
        val response = client.sendJson(HttpMethod.Post, "/auth/register", "{}")
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", errorObject(response.bodyAsText()).str("code"))
        response.assertSecurityHeaders()
    }

    @Test
    fun `un 401 sin token lleva las cabeceras`() = testApplication {
        setupApp()
        val response = client.sendJson(HttpMethod.Get, "/users/me")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("UNAUTHORIZED", errorObject(response.bodyAsText()).str("code"))
        response.assertSecurityHeaders()
    }

    @Test
    fun `un 404 por ruta inexistente lleva las cabeceras`() = testApplication {
        setupApp()
        val response = client.sendJson(HttpMethod.Get, "/ruta-que-no-existe")
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("NOT_FOUND", errorObject(response.bodyAsText()).str("code"))
        response.assertSecurityHeaders()
    }

    @Test
    fun `un 415 por Content-Type distinto de JSON lleva las cabeceras`() = testApplication {
        setupApp()
        val response = client.post("$API/auth/login") {
            contentType(ContentType.Text.Plain)
            setBody("hola")
        }
        assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
        assertEquals("UNSUPPORTED_MEDIA_TYPE", errorObject(response.bodyAsText()).str("code"))
        response.assertSecurityHeaders()
    }

    @Test
    fun `un 429 por exceso de peticiones lleva las cabeceras una sola vez`() = testApplication {
        setupApp()
        val body = jsonOf("refreshToken" to "token-inventado")
        // /auth/* admite 10 peticiones por minuto por IP. Con un refresh token inventado cada una da 401
        // sin gastar BCrypt, así que la prueba es rápida.
        repeat(10) {
            assertEquals(HttpStatusCode.Unauthorized, client.sendJson(HttpMethod.Post, "/auth/refresh", body).status)
        }
        val response = client.sendJson(HttpMethod.Post, "/auth/refresh", body)
        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        assertEquals("RATE_LIMITED", errorObject(response.bodyAsText()).str("code"))
        response.assertSecurityHeaders()
    }

    @Test
    fun `un 500 inesperado lleva las cabeceras y no expone detalles`() = testApplication {
        setupApp(extraRoutes = {
            get("/boom") { error("fallo interno con datos sensibles") }
        })
        val response = client.get("/boom")
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        val text = response.bodyAsText()
        assertEquals("INTERNAL_ERROR", errorObject(text).str("code"))
        assertFalse(text.contains("sensibles"), "el cuerpo del 500 no debe incluir el mensaje de la excepción")
        response.assertSecurityHeaders()
    }

    @Test
    fun `un cuerpo JSON sin charset en la peticion se sigue aceptando`() = testApplication {
        setupApp()
        // sendJson envía exactamente Content-Type: application/json, sin charset.
        val response = client.sendJson(
            HttpMethod.Post,
            "/auth/register",
            jsonOf("email" to "sincharset@example.com", "password" to "UnaClaveSegura123", "displayName" to "Sin charset"),
        )
        assertEquals(HttpStatusCode.Created, response.status)
        assertEquals("sincharset@example.com", response.json().getValue("user").jsonObject.str("email"))
    }
}
