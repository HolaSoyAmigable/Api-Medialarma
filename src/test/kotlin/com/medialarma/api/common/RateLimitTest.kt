package com.medialarma.api.common

import com.medialarma.api.accessToken
import com.medialarma.api.errorObject
import com.medialarma.api.jsonOf
import com.medialarma.api.registerUser
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import io.ktor.client.HttpClient
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Límites de la sección 8 del contrato: /auth/... 10 por minuto por IP y el resto 120 por minuto por usuario
 * (la clave es el sub del JWT). Las cabeceras X-RateLimit-* y Retry-After las agrega el plugin RateLimit de Ktor
 * (3.6.0): X-RateLimit-Limit/Remaining/Reset en las respuestas permitidas y Retry-After (segundos) en las 429.
 * Que la IP correcta se use detrás de Caddy ya lo prueba ForwardedHeadersTest.
 */
class RateLimitTest {

    private suspend fun HttpClient.refresh(): HttpResponse =
        sendJson(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to "token-inventado"))

    private suspend fun HttpClient.me(token: String): HttpResponse =
        sendJson(HttpMethod.Get, "/users/me", accessToken = token)

    @Test
    fun `la respuesta 429 de auth usa el formato uniforme y trae Retry-After`() = testApplication {
        setupApp()
        repeat(10) { assertEquals(HttpStatusCode.Unauthorized, client.refresh().status, "peticion ${it + 1}") }

        val response = client.refresh()

        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        val error = errorObject(response.bodyAsText())
        assertEquals("RATE_LIMITED", error.str("code"))
        assertTrue(error.str("message").isNotBlank())
        assertEquals(response.headers[HttpHeaders.XRequestId], error.str("requestId"))
        val retryAfter = response.headers[HttpHeaders.RetryAfter]?.toIntOrNull()
        assertNotNull(retryAfter, "Falta Retry-After o no es un entero")
        assertTrue(retryAfter in 1..60, "Retry-After fuera de 1 a 60: $retryAfter")
    }

    @Test
    fun `las respuestas permitidas traen X-RateLimit-Limit, Remaining y Reset`() = testApplication {
        setupApp()

        val auth = client.refresh()
        assertEquals("10", auth.headers["X-RateLimit-Limit"])
        assertEquals("9", auth.headers["X-RateLimit-Remaining"])
        assertNotNull(auth.headers["X-RateLimit-Reset"]?.toLongOrNull())

        val token = client.registerUser().accessToken()
        val api = client.me(token)
        assertEquals(HttpStatusCode.OK, api.status)
        assertEquals("120", api.headers["X-RateLimit-Limit"])
        assertEquals("119", api.headers["X-RateLimit-Remaining"])
    }

    @Test
    fun `dos usuarios tienen cubos separados en el resto de la API`() = testApplication {
        setupApp()
        val tokenA = client.registerUser(email = "a@example.com").accessToken()
        val tokenB = client.registerUser(email = "b@example.com").accessToken()

        repeat(120) { assertEquals(HttpStatusCode.OK, client.me(tokenA).status, "peticion ${it + 1}") }
        val limited = client.me(tokenA)

        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertEquals("RATE_LIMITED", errorObject(limited.bodyAsText()).str("code"))
        // El usuario B comparte IP con A, pero su cubo es otro.
        assertEquals(HttpStatusCode.OK, client.me(tokenB).status)
    }

    @Test
    fun `agotar el limite de auth no afecta al resto de la API`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken() // gasta 1 de las 10 de auth
        repeat(9) { assertEquals(HttpStatusCode.Unauthorized, client.refresh().status, "peticion ${it + 1}") }
        assertEquals(HttpStatusCode.TooManyRequests, client.refresh().status)

        assertEquals(HttpStatusCode.OK, client.me(token).status)
    }
}
