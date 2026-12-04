package com.medialarma.api.common

import com.medialarma.api.accessToken
import com.medialarma.api.errorObject
import com.medialarma.api.jsonOf
import com.medialarma.api.registerUser
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Cuenta borrada con access token todavía vigente (15 minutos). Decisión de seguridad: la API comprueba que el
 * usuario del token existe en cada petición autenticada, así que debe responder 401 UNAUTHORIZED en todas las
 * rutas protegidas, no solo en creación. Ver cambios-al-contrato.md, sección 3.2.
 */
class AccountDeletedTokenTest {

    private suspend fun io.ktor.client.HttpClient.deleteAccount(token: String) {
        assertEquals(HttpStatusCode.NoContent, sendJson(HttpMethod.Delete, "/users/me", accessToken = token).status)
    }

    private fun assertUnauthorized(status: HttpStatusCode, body: String) {
        assertEquals(HttpStatusCode.Unauthorized, status, body)
        assertEquals("UNAUTHORIZED", errorObject(body).str("code"))
    }

    @Test
    fun `un access token de una cuenta borrada responde 401 al crear un medicamento`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        client.deleteAccount(token)

        val body = jsonOf(
            "id" to UUID.randomUUID().toString(),
            "name" to "Paracetamol",
            "dosage" to "500 mg",
            "startDate" to "2026-10-30",
        )
        val response = client.sendJson(HttpMethod.Post, "/medications", body, token)

        assertUnauthorized(response.status, response.bodyAsText())
    }

    @Test
    fun `un access token de una cuenta borrada responde 401 al listar medicamentos`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        client.deleteAccount(token)

        val response = client.sendJson(HttpMethod.Get, "/medications", accessToken = token)

        assertUnauthorized(response.status, response.bodyAsText())
    }

    @Test
    fun `un access token de una cuenta borrada responde 401 al consultar el perfil`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        client.deleteAccount(token)

        val response = client.sendJson(HttpMethod.Get, "/users/me", accessToken = token)

        assertUnauthorized(response.status, response.bodyAsText())
    }

    @Test
    fun `un access token de una cuenta vigente sigue respondiendo 200`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Get, "/users/me", accessToken = token)

        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
    }
}
