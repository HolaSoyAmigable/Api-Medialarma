package com.medialarma.api.common

import com.medialarma.api.API
import com.medialarma.api.accessToken
import com.medialarma.api.errorObject
import com.medialarma.api.jsonOf
import com.medialarma.api.medications.MedicationRules
import com.medialarma.api.registerUser
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import com.medialarma.api.users.UserRules
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Auditoría de la tabla 7.9 (Fase 8): casos que antes terminaban en 500 porque llegaban a PostgreSQL
 * (texto con U+0000, fechas e instantes fuera de rango) y comprobaciones de la entrada "rara" en general.
 */
class ValidationAuditTest {

    private val farFuture = "%2B999999999-01-01T00:00:00Z" // en la URL, %2B es el signo +

    private fun detailFields(body: String): List<String> =
        errorObject(body).getValue("details").jsonArray.map { it.jsonObject.str("field") }

    private fun medicationBody(name: String = "Paracetamol", startDate: String = "2026-10-30") = jsonOf(
        "id" to UUID.randomUUID().toString(),
        "name" to name,
        "dosage" to "500 mg",
        "startDate" to startDate,
    )

    // ---------------------------------------------------------------- reglas (sin servidor)

    @Test
    fun `un texto con el caracter nulo se rechaza en correo, nombre visible, medicamento, dosis y notas`() {
        assertNotNull(UserRules.emailIssue("a\u0000b@example.com"))
        assertNotNull(UserRules.displayNameIssue("Os\u0000car"))
        assertNotNull(MedicationRules.nameIssue("Para\u0000cetamol"))
        assertNotNull(MedicationRules.dosageIssue("500\u0000 mg"))
        assertNotNull(MedicationRules.notesIssue("nota\u0000"))
        // Lo normal sigue siendo válido.
        assertNull(UserRules.displayNameIssue("Oscar"))
        assertNull(MedicationRules.notesIssue(null))
    }

    @Test
    fun `las fechas de medicamento solo admiten cuatro digitos de año`() {
        assertEquals(LocalDate.of(2026, 10, 30), MedicationRules.parseDate("2026-10-30"))
        assertNull(MedicationRules.parseDate("+999999999-01-01"))
        assertNull(MedicationRules.parseDate("-0001-01-01"))
        assertNull(MedicationRules.parseDate("0000-01-01"))
        assertNull(MedicationRules.parseDate("10000-01-01"))
        assertNull(MedicationRules.parseDate("2026-02-30"))
    }

    @Test
    fun `los instantes fuera del rango que admite PostgreSQL se rechazan`() {
        assertNotNull("0001-01-01T00:00:00Z".toInstantOrNull())
        assertNotNull("9999-12-31T23:59:59Z".toInstantOrNull())
        assertNull("0000-12-31T23:59:59Z".toInstantOrNull())
        assertNull("+10000-01-01T00:00:00Z".toInstantOrNull())
        assertNull("+999999999-01-01T00:00:00Z".toInstantOrNull())
    }

    @Test
    fun `updatedSince fuera de rango se reporta en updatedSince`() {
        val error = assertFailsWith<AppException.Validation> {
            SyncQueryParser.parse { name -> if (name == "updatedSince") "+999999999-01-01T00:00:00Z" else null }
        }
        assertEquals(listOf("updatedSince"), error.details?.map { it.field })
    }

    @Test
    fun `un cursor con un instante fuera de rango se rechaza y uno normal sigue funcionando`() {
        fun rawCursor(micros: Long) = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("$micros|${UUID.randomUUID()}".toByteArray(Charsets.UTF_8))

        assertNull(CursorCodec.decode(rawCursor(Long.MIN_VALUE)))
        assertNull(CursorCodec.decode(rawCursor(Long.MAX_VALUE)))

        val cursor = SyncCursor(Instant.parse("2026-10-30T15:00:00Z"), UUID.randomUUID())
        assertEquals(cursor, CursorCodec.decode(CursorCodec.encode(cursor)))
    }

    // ---------------------------------------------------------------- por HTTP

    @Test
    fun `una fecha de inicio absurda da 400 en startDate y no 500`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Post, "/medications", medicationBody(startDate = "+999999999-01-01"), token)

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(listOf("startDate"), detailFields(response.bodyAsText()))
    }

    @Test
    fun `un scheduledAt absurdo da 400 en scheduledAt y no 500`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val body = jsonOf(
            "id" to UUID.randomUUID().toString(),
            "medicationId" to UUID.randomUUID().toString(),
            "scheduledAt" to "+999999999-12-31T00:00:00Z",
            "status" to "SKIPPED",
        )

        val response = client.sendJson(HttpMethod.Post, "/intakes", body, token)

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", errorObject(response.bodyAsText()).str("code"))
        assertEquals(listOf("scheduledAt"), detailFields(response.bodyAsText()))
    }

    @Test
    fun `los parametros de listado absurdos dan 400 y no 500`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val from = client.sendJson(HttpMethod.Get, "/intakes?from=$farFuture", accessToken = token)
        assertEquals(HttpStatusCode.BadRequest, from.status)
        assertEquals(listOf("from"), detailFields(from.bodyAsText()))

        val since = client.sendJson(HttpMethod.Get, "/medications?updatedSince=$farFuture", accessToken = token)
        assertEquals(HttpStatusCode.BadRequest, since.status)
        assertEquals(listOf("updatedSince"), detailFields(since.bodyAsText()))

        val raw = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("${Long.MIN_VALUE}|${UUID.randomUUID()}".toByteArray(Charsets.UTF_8))
        val cursor = client.sendJson(HttpMethod.Get, "/schedules?cursor=$raw", accessToken = token)
        assertEquals(HttpStatusCode.BadRequest, cursor.status)
        assertEquals(listOf("cursor"), detailFields(cursor.bodyAsText()))
    }

    @Test
    fun `el caracter nulo da 400 al registrar y al crear, y 401 al iniciar sesion`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val register = client.sendJson(
            HttpMethod.Post,
            "/auth/register",
            jsonOf(
                "email" to "a\u0000b@example.com",
                "password" to "UnaClaveSegura123",
                "displayName" to "Os\u0000car",
            ),
        )
        assertEquals(HttpStatusCode.BadRequest, register.status)
        assertEquals(listOf("email", "displayName"), detailFields(register.bodyAsText()))

        val login = client.sendJson(
            HttpMethod.Post,
            "/auth/login",
            jsonOf("email" to "a\u0000b@example.com", "password" to "UnaClaveSegura123"),
        )
        assertEquals(HttpStatusCode.Unauthorized, login.status)
        assertEquals("INVALID_CREDENTIALS", errorObject(login.bodyAsText()).str("code"))

        val medication = client.sendJson(HttpMethod.Post, "/medications", medicationBody(name = "Para\u0000cetamol"), token)
        assertEquals(HttpStatusCode.BadRequest, medication.status)
        assertEquals(listOf("name"), detailFields(medication.bodyAsText()))
    }

    @Test
    fun `un JSON con tipos incorrectos da 400 MALFORMED_REQUEST`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val id = UUID.randomUUID()

        val bodies = listOf(
            """{"id":"$id","name":123,"dosage":"500 mg","startDate":"2026-10-30"}""",
            """{"id":"$id","name":"Paracetamol","dosage":"500 mg","startDate":"2026-10-30","active":"si"}""",
            """{"id":"$id","name":null,"dosage":"500 mg","startDate":"2026-10-30"}""",
            """[]""",
        )
        for (body in bodies) {
            val response = client.sendJson(HttpMethod.Post, "/medications", body, token)
            assertEquals(HttpStatusCode.BadRequest, response.status, body)
            assertEquals("MALFORMED_REQUEST", errorObject(response.bodyAsText()).str("code"), body)
        }
    }

    @Test
    fun `un Content-Type distinto de JSON da 415 UNSUPPORTED_MEDIA_TYPE en una ruta real`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.post("$API/medications") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Text.Plain)
            setBody("hola")
        }

        assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
        assertEquals("UNSUPPORTED_MEDIA_TYPE", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `un POST sin Content-Type ni cuerpo da un error 4xx con el formato uniforme`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Post, "/medications", body = null, accessToken = token)

        assertTrue(response.status.value in 400..499, "Se esperaba 4xx y llegó ${response.status}")
        assertTrue(errorObject(response.bodyAsText()).str("requestId").isNotBlank())
    }
}
