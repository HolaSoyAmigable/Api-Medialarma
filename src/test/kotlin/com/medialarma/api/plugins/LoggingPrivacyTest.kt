package com.medialarma.api.plugins

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
import com.medialarma.api.API
import com.medialarma.api.jsonOf
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.get
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.slf4j.LoggerFactory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Revisión de logs (Fase 8, 5.7): ningún log contiene cuerpos, query strings, tokens, contraseñas ni mensajes de
 * excepciones con datos del usuario, ni siquiera en un error 500 (de ese se registra la traza, sin los mensajes).
 * Cada prueba captura todo lo que se escribe en el log mientras corre la aplicación completa y busca textos
 * «centinela» (valores inventados y fáciles de reconocer) que no deben aparecer.
 */
class LoggingPrivacyTest {

    private val password = "Clave-Sentinela-9981"
    private val email = "sentinela@example.com"
    private val medicationName = "MEDICAMENTO-SENTINELA"
    private val notes = "NOTA-SENTINELA-4417"
    private val queryValue = "CONSULTA-SENTINELA"
    private val badBody = "CUERPO-SENTINELA"
    private val fakeToken = "TOKEN-FALSO-SENTINELA"
    private val exceptionMessage = "MENSAJE-SENTINELA-CON-CORREO-oscar@example.com"
    private val causeMessage = "CAUSA-SENTINELA-CON-NOTA"

    /** Tokens reales emitidos durante la prueba; ninguno debe aparecer en el log. */
    private val tokensSeen = mutableListOf<String>()

    /** Se engancha al logger raíz y guarda todos los eventos (mensaje, MDC y traza completa) como texto. */
    private class LogCapture : AutoCloseable {
        private val root = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        private val appender = ListAppender<ILoggingEvent>().also {
            it.start()
            root.addAppender(it)
        }

        val text: String
            get() = appender.list.joinToString("\n") { event ->
                buildString {
                    append(event.formattedMessage).append(' ').append(event.mdcPropertyMap)
                    event.throwableProxy?.let { append('\n').append(ThrowableProxyUtil.asString(it)) }
                }
            }

        override fun close() {
            root.detachAppender(appender)
            appender.stop()
        }
    }

    @Test
    fun `un error 500 se registra con su traza pero sin los mensajes de la excepcion`() {
        var requestId: String? = null
        val text = LogCapture().use { logs ->
            testApplication {
                setupApp(
                    extraRoutes = {
                        get("/boom") { throw IllegalStateException(exceptionMessage, RuntimeException(causeMessage)) }
                    },
                )
                val response = client.get("/boom")
                assertEquals(HttpStatusCode.InternalServerError, response.status)
                requestId = response.headers[HttpHeaders.XRequestId]
            }
            logs.text
        }

        assertNotNull(requestId)
        assertTrue("Error no controlado" in text, "El 500 no se registró")
        assertTrue(requestId!! in text, "El log no trae el requestId")
        assertTrue("java.lang.IllegalStateException" in text, "Falta el tipo de la excepción")
        assertTrue("java.lang.RuntimeException" in text, "Falta el tipo de la causa")
        assertTrue("LoggingPrivacyTest" in text, "Falta la traza (líneas at ...)")
        assertFalse(exceptionMessage in text, "El mensaje de la excepción llegó al log")
        assertFalse(causeMessage in text, "El mensaje de la causa llegó al log")
        assertFalse("oscar@example.com" in text)
    }

    @Test
    fun `una sesion completa no deja contrasenas, tokens, cuerpos, queries ni notas en los logs`() {
        val text = LogCapture().use { logs ->
            testApplication {
                setupApp(extraRoutes = { get("/boom") { throw IllegalStateException(exceptionMessage) } })

                val register = client.sendJson(
                    HttpMethod.Post, "/auth/register",
                    jsonOf("email" to email, "password" to password, "displayName" to "Sentinela"),
                )
                assertEquals(HttpStatusCode.Created, register.status)
                val tokens = Json.parseToJsonElement(register.bodyAsText()).jsonObject.getValue("tokens").jsonObject
                val accessToken = tokens.str("accessToken")
                val refreshToken = tokens.str("refreshToken")
                tokensSeen += listOf(accessToken, refreshToken)

                client.sendJson(HttpMethod.Post, "/auth/login", jsonOf("email" to email, "password" to password + "x"))
                val refreshed = client.sendJson(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to refreshToken))
                assertEquals(HttpStatusCode.OK, refreshed.status)
                tokensSeen += Json.parseToJsonElement(refreshed.bodyAsText()).jsonObject.str("refreshToken")
                client.sendJson(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to refreshToken)) // reutilizado: 401

                val created = client.sendJson(
                    HttpMethod.Post, "/medications",
                    jsonOf(
                        "id" to java.util.UUID.randomUUID().toString(),
                        "name" to medicationName,
                        "dosage" to "500 mg",
                        "notes" to notes,
                        "startDate" to "2026-10-30",
                    ),
                    accessToken,
                )
                assertEquals(HttpStatusCode.Created, created.status)

                client.sendJson(HttpMethod.Get, "/medications?updatedSince=$queryValue", accessToken = accessToken)
                client.sendJson(HttpMethod.Get, "/medications?cursor=$queryValue", accessToken = accessToken)
                client.sendJson(HttpMethod.Get, "/medications?limit=$queryValue", accessToken = accessToken)
                client.sendJson(HttpMethod.Post, "/medications", """{"name": $badBody""", accessToken)
                client.sendJson(HttpMethod.Get, "/users/me", accessToken = fakeToken)
                client.get("/boom")
            }
            logs.text
        }

        // Que la captura funciona: si no apareciera nada, la prueba pasaría sin demostrar nada.
        assertTrue("POST $API/auth/register -> 201" in text, "La captura no vio la petición de registro")
        assertTrue("GET /boom -> 500" in text)

        val forbidden = listOf(password, email, medicationName, notes, queryValue, "updatedSince", badBody, fakeToken, exceptionMessage) + tokensSeen
        for (secret in forbidden) {
            assertFalse(secret in text, "Apareció en los logs: $secret")
        }
    }

    @Test
    fun `withoutMessages conserva tipos y trazas y elimina los mensajes`() {
        val original = IllegalStateException(exceptionMessage, RuntimeException(causeMessage))

        val redacted = original.withoutMessages()

        assertEquals("java.lang.IllegalStateException", redacted.message)
        assertEquals("java.lang.RuntimeException", redacted.cause?.message)
        assertContentEquals(original.stackTrace, redacted.stackTrace)
        assertContentEquals(original.cause!!.stackTrace, redacted.cause!!.stackTrace)
        assertNull(redacted.cause?.cause)
    }

    @Test
    fun `withoutMessages termina aunque las causas formen un ciclo`() {
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        a.initCause(b) // a -> b -> a

        var depth = 0
        var current: Throwable? = b.withoutMessages()
        while (current != null) {
            depth++
            current = current.cause
        }

        assertTrue(depth in 1..10, "Profundidad inesperada: $depth")
    }

    @Test
    fun `la configuracion de logback deja la raiz en INFO y no activa niveles detallados`() {
        val xml = requireNotNull(javaClass.classLoader.getResourceAsStream("logback.xml")) {
            "No se encontró logback.xml en resources"
        }.use { it.readBytes().toString(Charsets.UTF_8) }

        assertTrue(xml.contains("<root level=\"INFO\">"))
        assertFalse(xml.contains("DEBUG", ignoreCase = true))
        assertFalse(xml.contains("TRACE", ignoreCase = true))
    }
}
