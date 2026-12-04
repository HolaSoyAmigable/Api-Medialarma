package com.medialarma.api.users

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.medialarma.api.TEST_JWT_AUDIENCE
import com.medialarma.api.TEST_JWT_ISSUER
import com.medialarma.api.TEST_JWT_SECRET
import com.medialarma.api.accessToken
import com.medialarma.api.errorObject
import com.medialarma.api.json
import com.medialarma.api.jsonOf
import com.medialarma.api.refreshToken
import com.medialarma.api.registerUser
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.util.Date
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Crea un JWT con los mismos datos que emite la API, pero con la expiración y el secreto que se indiquen. */
private fun forgeToken(secret: String, expiresAt: Instant): String =
    JWT.create()
        .withIssuer(TEST_JWT_ISSUER)
        .withAudience(TEST_JWT_AUDIENCE)
        .withSubject(UUID.randomUUID().toString())
        .withIssuedAt(Date.from(expiresAt.minusSeconds(900)))
        .withExpiresAt(Date.from(expiresAt))
        .sign(Algorithm.HMAC256(secret))

class UserRoutesTest {

    @Test
    fun `sin token da 401 UNAUTHORIZED con el formato uniforme`() = testApplication {
        setupApp()

        val response = client.sendJson(HttpMethod.Get, "/users/me")
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("UNAUTHORIZED", error.str("code"))
        assertEquals(response.headers["X-Request-Id"], error.str("requestId"))
    }

    @Test
    fun `un token que no es JWT da 401 UNAUTHORIZED`() = testApplication {
        setupApp()

        val response = client.sendJson(HttpMethod.Get, "/users/me", accessToken = "esto-no-es-un-jwt")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("UNAUTHORIZED", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `un token expirado con firma valida da 401 TOKEN_EXPIRED`() = testApplication {
        setupApp()
        val expired = forgeToken(TEST_JWT_SECRET, Instant.now().minusSeconds(3600))

        val response = client.sendJson(HttpMethod.Get, "/users/me", accessToken = expired)

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("TOKEN_EXPIRED", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `un token firmado con otro secreto da 401 UNAUTHORIZED aunque este expirado`() = testApplication {
        setupApp()
        val forged = forgeToken("otro-secreto-otro-secreto-otro-secreto-123", Instant.now().minusSeconds(3600))

        val response = client.sendJson(HttpMethod.Get, "/users/me", accessToken = forged)

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("UNAUTHORIZED", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `cada usuario ve solo su propio perfil`() = testApplication {
        setupApp()
        val ana = client.registerUser(email = "ana@example.com", displayName = "Ana")
        val beto = client.registerUser(email = "beto@example.com", displayName = "Beto")

        val anaMe = client.sendJson(HttpMethod.Get, "/users/me", accessToken = ana.accessToken()).json()
        val betoMe = client.sendJson(HttpMethod.Get, "/users/me", accessToken = beto.accessToken()).json()

        assertEquals("ana@example.com", anaMe.str("email"))
        assertEquals("beto@example.com", betoMe.str("email"))
    }

    @Test
    fun `el perfil no incluye datos sensibles`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val text = client.sendJson(HttpMethod.Get, "/users/me", accessToken = token).bodyAsText()

        assertFalse(text.contains("password", ignoreCase = true))
        assertFalse(text.contains("hash", ignoreCase = true))
    }

    @Test
    fun `PUT actualiza el perfil, recorta espacios y persiste`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val update = client.sendJson(
            HttpMethod.Put,
            "/users/me",
            jsonOf("displayName" to "  Oscar Editado  ", "timezone" to "Europe/Madrid"),
            accessToken = token,
        )
        val updated = update.json()
        assertEquals(HttpStatusCode.OK, update.status)
        assertEquals("Oscar Editado", updated.str("displayName"))
        assertEquals("Europe/Madrid", updated.str("timezone"))

        val reread = client.sendJson(HttpMethod.Get, "/users/me", accessToken = token).json()
        assertEquals("Oscar Editado", reread.str("displayName"))
        assertEquals("Europe/Madrid", reread.str("timezone"))
    }

    @Test
    fun `PUT con datos invalidos da 400 con details de displayName y timezone`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(
            HttpMethod.Put,
            "/users/me",
            jsonOf("displayName" to "", "timezone" to "Marte/Olimpo"),
            accessToken = token,
        )
        val error = errorObject(response.bodyAsText())
        val fields = error.getValue("details").jsonArray.map { it.jsonObject.str("field") }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        assertEquals(setOf("displayName", "timezone"), fields.toSet())
    }

    @Test
    fun `DELETE elimina la cuenta y deja sin efecto login, refresh y el token vigente`() = testApplication {
        setupApp()
        val registered = client.registerUser()

        val delete = client.sendJson(HttpMethod.Delete, "/users/me", accessToken = registered.accessToken())
        assertEquals(HttpStatusCode.NoContent, delete.status)

        val login = client.sendJson(
            HttpMethod.Post,
            "/auth/login",
            jsonOf("email" to "oscar@example.com", "password" to "UnaClaveSegura123"),
        )
        assertEquals(HttpStatusCode.Unauthorized, login.status)
        assertEquals("INVALID_CREDENTIALS", errorObject(login.bodyAsText()).str("code"))

        val refresh = client.sendJson(
            HttpMethod.Post,
            "/auth/refresh",
            jsonOf("refreshToken" to registered.refreshToken()),
        )
        assertEquals(HttpStatusCode.Unauthorized, refresh.status)
        assertEquals("INVALID_REFRESH_TOKEN", errorObject(refresh.bodyAsText()).str("code"))

        // El access token sigue vigente unos minutos, pero la cuenta ya no existe: la API lo rechaza con 401.
        val me = client.sendJson(HttpMethod.Get, "/users/me", accessToken = registered.accessToken())
        assertEquals(HttpStatusCode.Unauthorized, me.status)
        assertEquals("UNAUTHORIZED", errorObject(me.bodyAsText()).str("code"))
    }

    @Test
    fun `la peticion 121 a users me en un minuto da 429 RATE_LIMITED`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        repeat(120) {
            val ok = client.sendJson(HttpMethod.Get, "/users/me", accessToken = token)
            assertEquals(HttpStatusCode.OK, ok.status)
        }
        val limited = client.sendJson(HttpMethod.Get, "/users/me", accessToken = token)

        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertEquals("RATE_LIMITED", errorObject(limited.bodyAsText()).str("code"))
    }
}