package com.medialarma.api.auth

import com.medialarma.api.accessToken
import com.medialarma.api.errorObject
import com.medialarma.api.json
import com.medialarma.api.jsonOf
import com.medialarma.api.refreshToken
import com.medialarma.api.registerBody
import com.medialarma.api.registerUser
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class AuthRoutesTest {

    @Test
    fun `registrar crea la cuenta y no expone la contrasena`() = testApplication {
        setupApp()

        val response = client.sendJson(HttpMethod.Post, "/auth/register", registerBody())
        val text = response.bodyAsText()
        val body = Json.parseToJsonElement(text).jsonObject
        val tokens = body.getValue("tokens").jsonObject

        assertEquals(HttpStatusCode.Created, response.status)
        assertEquals("oscar@example.com", body.getValue("user").jsonObject.str("email"))
        assertEquals("Bearer", tokens.str("tokenType"))
        assertEquals(900, tokens.getValue("expiresIn").jsonPrimitive.int)
        assertFalse(text.contains("UnaClaveSegura123"))
        assertFalse(text.contains("password", ignoreCase = true))
    }

    @Test
    fun `registrar con un correo repetido da 409 aunque cambien las mayusculas`() = testApplication {
        setupApp()
        client.registerUser(email = "oscar@example.com")

        val response = client.sendJson(
            HttpMethod.Post,
            "/auth/register",
            registerBody(email = "OSCAR@Example.com"),
        )

        assertEquals(HttpStatusCode.Conflict, response.status)
        assertEquals("EMAIL_ALREADY_EXISTS", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `registrar con datos invalidos da 400 con details por campo`() = testApplication {
        setupApp()

        val response = client.sendJson(
            HttpMethod.Post,
            "/auth/register",
            registerBody(email = "no-es-un-correo", password = "corta", displayName = ""),
        )
        val error = errorObject(response.bodyAsText())
        val fields = error.getValue("details").jsonArray.map { it.jsonObject.str("field") }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        assertEquals(listOf("email", "password", "displayName"), fields)
    }

    @Test
    fun `login correcto entrega un token que sirve en users me`() = testApplication {
        setupApp()
        client.registerUser()

        val login = client.sendJson(
            HttpMethod.Post,
            "/auth/login",
            jsonOf("email" to "oscar@example.com", "password" to "UnaClaveSegura123"),
        )
        assertEquals(HttpStatusCode.OK, login.status)

        val me = client.sendJson(HttpMethod.Get, "/users/me", accessToken = login.json().accessToken())
        assertEquals(HttpStatusCode.OK, me.status)
        assertEquals("oscar@example.com", me.json().str("email"))
    }

    @Test
    fun `contrasena incorrecta y correo inexistente dan el mismo 401`() = testApplication {
        setupApp()
        client.registerUser()

        val wrongPassword = client.sendJson(
            HttpMethod.Post,
            "/auth/login",
            jsonOf("email" to "oscar@example.com", "password" to "otra-clave-123"),
        )
        val unknownEmail = client.sendJson(
            HttpMethod.Post,
            "/auth/login",
            jsonOf("email" to "nadie@example.com", "password" to "otra-clave-123"),
        )
        val first = errorObject(wrongPassword.bodyAsText())
        val second = errorObject(unknownEmail.bodyAsText())

        assertEquals(HttpStatusCode.Unauthorized, wrongPassword.status)
        assertEquals(HttpStatusCode.Unauthorized, unknownEmail.status)
        assertEquals("INVALID_CREDENTIALS", first.str("code"))
        assertEquals(first.str("code"), second.str("code"))
        assertEquals(first.str("message"), second.str("message"))
    }

    @Test
    fun `login con cuerpo vacio da 401 INVALID_CREDENTIALS`() = testApplication {
        setupApp()

        val response = client.sendJson(HttpMethod.Post, "/auth/login", "{}")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("INVALID_CREDENTIALS", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `login con JSON roto da 400 MALFORMED_REQUEST`() = testApplication {
        setupApp()

        val response = client.sendJson(HttpMethod.Post, "/auth/login", "{esto no es json")

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("MALFORMED_REQUEST", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `refresh rota los tokens y no incluye el usuario`() = testApplication {
        setupApp()
        val oldRefresh = client.registerUser().refreshToken()

        val response = client.sendJson(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to oldRefresh))
        val body = response.json()

        assertEquals(HttpStatusCode.OK, response.status)
        assertNull(body["user"])
        assertNotEquals(oldRefresh, body.str("refreshToken"))

        val me = client.sendJson(HttpMethod.Get, "/users/me", accessToken = body.str("accessToken"))
        assertEquals(HttpStatusCode.OK, me.status)
    }

    @Test
    fun `reutilizar un refresh token viejo da 401 y revoca tambien el vigente`() = testApplication {
        setupApp()
        val oldRefresh = client.registerUser().refreshToken()
        val newRefresh = client
            .sendJson(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to oldRefresh))
            .json()
            .str("refreshToken")

        val reuse = client.sendJson(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to oldRefresh))
        assertEquals(HttpStatusCode.Unauthorized, reuse.status)
        assertEquals("INVALID_REFRESH_TOKEN", errorObject(reuse.bodyAsText()).str("code"))

        val afterReuse = client.sendJson(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to newRefresh))
        assertEquals(HttpStatusCode.Unauthorized, afterReuse.status)
    }

    @Test
    fun `refresh con un token inventado da 401 INVALID_REFRESH_TOKEN`() = testApplication {
        setupApp()

        val response = client.sendJson(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to "inventado"))

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("INVALID_REFRESH_TOKEN", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `logout da 204 y el refresh token deja de servir`() = testApplication {
        setupApp()
        val refresh = client.registerUser().refreshToken()

        val logout = client.sendJson(HttpMethod.Post, "/auth/logout", jsonOf("refreshToken" to refresh))
        assertEquals(HttpStatusCode.NoContent, logout.status)

        val afterLogout = client.sendJson(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to refresh))
        assertEquals(HttpStatusCode.Unauthorized, afterLogout.status)
    }

    @Test
    fun `logout es idempotente y siempre responde 204`() = testApplication {
        setupApp()
        val refresh = client.registerUser().refreshToken()

        val first = client.sendJson(HttpMethod.Post, "/auth/logout", jsonOf("refreshToken" to refresh))
        val second = client.sendJson(HttpMethod.Post, "/auth/logout", jsonOf("refreshToken" to refresh))
        val unknown = client.sendJson(HttpMethod.Post, "/auth/logout", jsonOf("refreshToken" to "no-existe"))

        assertEquals(HttpStatusCode.NoContent, first.status)
        assertEquals(HttpStatusCode.NoContent, second.status)
        assertEquals(HttpStatusCode.NoContent, unknown.status)
    }

    @Test
    fun `la peticion 11 a auth en un minuto da 429 RATE_LIMITED`() = testApplication {
        setupApp()

        // Se usa logout porque es barato (no calcula BCrypt) y también cuenta para el límite de /auth/*.
        repeat(10) {
            val ok = client.sendJson(HttpMethod.Post, "/auth/logout", jsonOf("refreshToken" to "x"))
            assertEquals(HttpStatusCode.NoContent, ok.status)
        }
        val limited = client.sendJson(HttpMethod.Post, "/auth/logout", jsonOf("refreshToken" to "x"))

        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertEquals("RATE_LIMITED", errorObject(limited.bodyAsText()).str("code"))
    }
}