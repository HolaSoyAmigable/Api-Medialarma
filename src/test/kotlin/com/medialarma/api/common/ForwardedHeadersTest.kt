package com.medialarma.api.common

import com.medialarma.api.API
import com.medialarma.api.jsonOf
import com.medialarma.api.setupApp
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * El límite de /auth/... (10 por minuto) se cuenta por IP. Detrás de Caddy la IP real viaja en X-Forwarded-For
 * (ver configureForwardedHeaders). Todas las pruebas usan /auth/refresh con un token inventado: responde 401
 * sin gastar BCrypt, y la petición número 11 de un mismo cubo responde 429.
 */
class ForwardedHeadersTest {

    private val refreshBody = jsonOf("refreshToken" to "token-inventado")

    private suspend fun HttpClient.refresh(forwardedFor: String?): HttpResponse =
        post("$API/auth/refresh") {
            if (forwardedFor != null) header("X-Forwarded-For", forwardedFor)
            contentType(ContentType.Application.Json)
            setBody(refreshBody)
        }

    /** Gasta las 10 peticiones que permite el cubo de [forwardedFor]. */
    private suspend fun HttpClient.exhaust(forwardedFor: String?) {
        repeat(10) {
            assertEquals(HttpStatusCode.Unauthorized, refresh(forwardedFor).status, "petición ${it + 1}")
        }
    }

    @Test
    fun `IP distinta en X-Forwarded-For usa un cubo distinto`() = testApplication {
        setupApp()
        client.exhaust("203.0.113.10")
        assertEquals(HttpStatusCode.TooManyRequests, client.refresh("203.0.113.10").status)

        // Otro cliente detrás del mismo proxy no debe verse afectado.
        assertEquals(HttpStatusCode.Unauthorized, client.refresh("203.0.113.20").status)
    }

    @Test
    fun `la misma IP en X-Forwarded-For comparte el cubo`() = testApplication {
        setupApp()
        client.exhaust("203.0.113.10")
        assertEquals(HttpStatusCode.TooManyRequests, client.refresh("203.0.113.10").status)
        assertEquals(HttpStatusCode.TooManyRequests, client.refresh("203.0.113.10").status)
    }

    @Test
    fun `con varios valores se usa el ultimo, el que agrega el proxy`() = testApplication {
        setupApp()
        // El primer valor cambia en cada petición (lo que haría un cliente que intenta evadir el límite),
        // pero el último, el de Caddy, es siempre el mismo.
        repeat(10) {
            assertEquals(HttpStatusCode.Unauthorized, client.refresh("198.51.100.$it, 203.0.113.10").status)
        }
        assertEquals(HttpStatusCode.TooManyRequests, client.refresh("198.51.100.99, 203.0.113.10").status)
        assertEquals(HttpStatusCode.Unauthorized, client.refresh("198.51.100.99, 203.0.113.20").status)
    }

    @Test
    fun `sin X-Forwarded-For todas las peticiones comparten el cubo de la conexion`() = testApplication {
        setupApp()
        client.exhaust(null)
        assertEquals(HttpStatusCode.TooManyRequests, client.refresh(null).status)

        // Una petición con IP reenviada sí tiene su propio cubo.
        assertEquals(HttpStatusCode.Unauthorized, client.refresh("203.0.113.30").status)
    }
}
