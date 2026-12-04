package com.medialarma.api.intakes

import com.medialarma.api.accessToken
import com.medialarma.api.errorObject
import com.medialarma.api.json
import com.medialarma.api.jsonOf
import com.medialarma.api.registerUser
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Pruebas de las rutas /intakes con la aplicación real y PostgreSQL (Testcontainers). */
class IntakeRoutesTest {

    private val slot = "2026-10-30T14:00:00Z"
    private val takenAt = "2026-10-30T14:05:12Z"

    private fun intakeBody(
        medicationId: UUID,
        id: UUID = UUID.randomUUID(),
        scheduleId: UUID? = null,
        scheduledAt: String = slot,
        status: String = "TAKEN",
        takenAt: String? = if (status == "TAKEN") this.takenAt else null,
    ): String = buildJsonObject {
        put("id", id.toString())
        put("medicationId", medicationId.toString())
        put("scheduleId", scheduleId?.toString())
        put("scheduledAt", scheduledAt)
        put("status", status)
        put("takenAt", takenAt)
    }.toString()

    /** Crea un medicamento por la API y devuelve su id. */
    private suspend fun HttpClient.createMedication(token: String): UUID {
        val id = UUID.randomUUID()
        val response = sendJson(
            HttpMethod.Post,
            "/medications",
            jsonOf("id" to id.toString(), "name" to "Paracetamol", "dosage" to "500 mg", "startDate" to "2026-10-30"),
            token,
        )
        check(response.status == HttpStatusCode.Created) { "No se pudo crear el medicamento: ${response.status}" }
        return id
    }

    /** Crea un horario por la API y devuelve su id. */
    private suspend fun HttpClient.createSchedule(token: String, medicationId: UUID): UUID {
        val id = UUID.randomUUID()
        val body = buildJsonObject {
            put("id", id.toString())
            put("medicationId", medicationId.toString())
            put("timeOfDay", "08:00")
            put("daysOfWeek", buildJsonArray { listOf(1, 2, 3, 4, 5).forEach { add(it) } })
        }.toString()
        val response = sendJson(HttpMethod.Post, "/schedules", body, token)
        check(response.status == HttpStatusCode.Created) { "No se pudo crear el horario: ${response.status}" }
        return id
    }

    @Test
    fun `sin token da 401 en todas las rutas de tomas`() = testApplication {
        setupApp()
        val id = UUID.randomUUID()

        listOf(
            HttpMethod.Get to "/intakes",
            HttpMethod.Post to "/intakes",
            HttpMethod.Get to "/intakes/$id",
            HttpMethod.Put to "/intakes/$id",
            HttpMethod.Delete to "/intakes/$id",
        ).forEach { (method, path) ->
            val body = intakeBody(UUID.randomUUID(), id).takeIf { method != HttpMethod.Get }
            assertEquals(HttpStatusCode.Unauthorized, client.sendJson(method, path, body).status, "$method $path")
        }
    }

    @Test
    fun `POST crea con 201 y repetirlo devuelve 200 con lo guardado`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val scheduleId = client.createSchedule(token, medicationId)
        val id = UUID.randomUUID()

        val first = client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, id, scheduleId), token)
        assertEquals(HttpStatusCode.Created, first.status)
        val created = first.json()
        assertEquals(id.toString(), created.str("id"))
        assertEquals(medicationId.toString(), created.str("medicationId"))
        assertEquals(scheduleId.toString(), created.str("scheduleId"))
        assertEquals(slot, created.str("scheduledAt"))
        assertEquals("TAKEN", created.str("status"))
        assertEquals(takenAt, created.str("takenAt"))
        assertEquals(JsonNull, created.getValue("deletedAt"))

        // Mismo id con otro estado: no se modifica nada, se devuelve lo que ya estaba.
        val again = client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, id, scheduleId, status = "SKIPPED"), token)
        assertEquals(HttpStatusCode.OK, again.status)
        assertEquals("TAKEN", again.json().str("status"))

        val list = client.sendJson(HttpMethod.Get, "/intakes", accessToken = token).json()
        assertEquals(1, list.getValue("items").jsonArray.size)
    }

    @Test
    fun `una toma omitida sin takenAt ni horario se guarda con nulos explicitos`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)

        val response = client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, status = "SKIPPED"), token)

        assertEquals(HttpStatusCode.Created, response.status)
        val created = response.json()
        assertEquals("SKIPPED", created.str("status"))
        assertEquals(JsonNull, created.getValue("takenAt"))
        assertEquals(JsonNull, created.getValue("scheduleId"))
    }

    @Test
    fun `la regla de takenAt da 400 VALIDATION_ERROR en los dos sentidos`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)

        val missing = client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, status = "TAKEN", takenAt = null), token)
        val extra = client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, status = "MISSED", takenAt = takenAt), token)

        for (response in listOf(missing, extra)) {
            val error = errorObject(response.bodyAsText())
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals("VALIDATION_ERROR", error.str("code"))
            assertEquals("takenAt", error.getValue("details").jsonArray.single().jsonObject.str("field"))
        }
    }

    @Test
    fun `un cuerpo invalido da 400 VALIDATION_ERROR con los campos señalados`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(
            HttpMethod.Post,
            "/intakes",
            jsonOf("id" to "no-uuid", "medicationId" to "abc", "scheduledAt" to "ayer", "status" to "DONE"),
            token,
        )
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        val fields = error.getValue("details").jsonArray.map { it.jsonObject.str("field") }
        assertEquals(listOf("id", "medicationId", "scheduledAt", "status"), fields)
    }

    @Test
    fun `un medicamento o un horario invalido da 400 INVALID_REFERENCE`() = testApplication {
        setupApp()
        val owner = client.registerUser(email = "dueno@example.com").accessToken()
        val other = client.registerUser(email = "otro@example.com").accessToken()
        val ownersMedication = client.createMedication(owner)
        val ownersSchedule = client.createSchedule(owner, ownersMedication)
        val othersMedication = client.createMedication(other)

        val bodies = listOf(
            intakeBody(UUID.randomUUID()),
            intakeBody(ownersMedication),
            intakeBody(othersMedication, scheduleId = UUID.randomUUID()),
            intakeBody(othersMedication, scheduleId = ownersSchedule),
        )
        for (body in bodies) {
            val response = client.sendJson(HttpMethod.Post, "/intakes", body, other)

            assertEquals(HttpStatusCode.BadRequest, response.status, body)
            assertEquals("INVALID_REFERENCE", errorObject(response.bodyAsText()).str("code"), body)
        }
    }

    @Test
    fun `otra toma del mismo medicamento a la misma hora da 409 DUPLICATE_INTAKE`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val otherMedicationId = client.createMedication(token)
        client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId), token)

        val duplicate = client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId), token)
        assertEquals(HttpStatusCode.Conflict, duplicate.status)
        assertEquals("DUPLICATE_INTAKE", errorObject(duplicate.bodyAsText()).str("code"))

        // Otro medicamento a la misma hora, u otra hora del mismo medicamento: sin problema.
        assertEquals(HttpStatusCode.Created, client.sendJson(HttpMethod.Post, "/intakes", intakeBody(otherMedicationId), token).status)
        assertEquals(
            HttpStatusCode.Created,
            client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, scheduledAt = "2026-10-30T22:00:00Z"), token).status,
        )
    }

    @Test
    fun `borrar una toma libera su ranura para registrar otra`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val first = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, first), token)

        assertEquals(HttpStatusCode.NoContent, client.sendJson(HttpMethod.Delete, "/intakes/$first", accessToken = token).status)

        val second = client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId), token)
        assertEquals(HttpStatusCode.Created, second.status)
    }

    @Test
    fun `GET por id, PUT y DELETE funcionan sobre una toma propia`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val id = UUID.randomUUID()
        val created = client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, id, status = "MISSED"), token).json()

        val fetched = client.sendJson(HttpMethod.Get, "/intakes/$id", accessToken = token)
        assertEquals(HttpStatusCode.OK, fetched.status)
        assertEquals("MISSED", fetched.json().str("status"))

        // MISSED -> TAKEN: ahora takenAt es obligatorio. Se manda el objeto completo, como haría la app.
        val updated = client.sendJson(HttpMethod.Put, "/intakes/$id", intakeBody(medicationId, id, status = "TAKEN"), token)
        assertEquals(HttpStatusCode.OK, updated.status)
        val updatedJson = updated.json()
        assertEquals("TAKEN", updatedJson.str("status"))
        assertEquals(takenAt, updatedJson.str("takenAt"))
        assertEquals(created.str("createdAt"), updatedJson.str("createdAt"))

        // TAKEN -> SKIPPED: takenAt vuelve a null.
        val skipped = client.sendJson(HttpMethod.Put, "/intakes/$id", intakeBody(medicationId, id, status = "SKIPPED"), token).json()
        assertEquals("SKIPPED", skipped.str("status"))
        assertEquals(JsonNull, skipped.getValue("takenAt"))

        // Borrar dos veces: las dos terminan en 204 (DELETE idempotente).
        assertEquals(HttpStatusCode.NoContent, client.sendJson(HttpMethod.Delete, "/intakes/$id", accessToken = token).status)
        assertEquals(HttpStatusCode.NoContent, client.sendJson(HttpMethod.Delete, "/intakes/$id", accessToken = token).status)
        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Get, "/intakes/$id", accessToken = token).status)

        val withDeleted = client.sendJson(HttpMethod.Get, "/intakes?includeDeleted=true", accessToken = token).json()
        val item = withDeleted.getValue("items").jsonArray.single().jsonObject
        assertNotEquals(JsonNull, item.getValue("deletedAt"))
    }

    @Test
    fun `un PUT con otro medicamento o con otra hora programada da 400 y no cambia nada`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val otherMedicationId = client.createMedication(token)
        val id = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, id), token)

        val response = client.sendJson(
            HttpMethod.Put,
            "/intakes/$id",
            intakeBody(otherMedicationId, id, scheduledAt = "2026-10-30T15:00:00Z", status = "SKIPPED"),
            token,
        )
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        assertEquals(listOf("medicationId", "scheduledAt"), error.getValue("details").jsonArray.map { it.jsonObject.str("field") })
        val stored = client.sendJson(HttpMethod.Get, "/intakes/$id", accessToken = token).json()
        assertEquals("TAKEN", stored.str("status"))
        assertEquals(slot, stored.str("scheduledAt"))
    }

    @Test
    fun `un usuario no puede ver ni tocar tomas de otro y recibe 404`() = testApplication {
        setupApp()
        val owner = client.registerUser(email = "dueno@example.com").accessToken()
        val intruder = client.registerUser(email = "intruso@example.com").accessToken()
        val medicationId = client.createMedication(owner)
        val id = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, id), owner)

        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Get, "/intakes/$id", accessToken = intruder).status)
        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Put, "/intakes/$id", intakeBody(medicationId, id, status = "SKIPPED"), intruder).status)
        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Delete, "/intakes/$id", accessToken = intruder).status)
        val intruderList = client.sendJson(HttpMethod.Get, "/intakes?includeDeleted=true", accessToken = intruder).json()
        assertEquals(0, intruderList.getValue("items").jsonArray.size)

        val original = client.sendJson(HttpMethod.Get, "/intakes/$id", accessToken = owner).json()
        assertEquals("TAKEN", original.str("status"))
        assertEquals(JsonNull, original.getValue("deletedAt"))
    }

    @Test
    fun `borrar el medicamento conserva las tomas`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val scheduleId = client.createSchedule(token, medicationId)
        val id = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationId, id, scheduleId), token)

        assertEquals(HttpStatusCode.NoContent, client.sendJson(HttpMethod.Delete, "/medications/$medicationId", accessToken = token).status)

        // El historial se conserva (contrato 7.5): la toma sigue ahi, sin marca de borrado.
        val intake = client.sendJson(HttpMethod.Get, "/intakes/$id", accessToken = token)
        assertEquals(HttpStatusCode.OK, intake.status)
        assertEquals(JsonNull, intake.json().getValue("deletedAt"))
    }

    @Test
    fun `los filtros medicationId, status, from y to del listado funcionan`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationA = client.createMedication(token)
        val medicationB = client.createMedication(token)
        val morning = UUID.randomUUID()
        val noon = UUID.randomUUID()
        val other = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationA, morning, scheduledAt = "2026-10-30T08:00:00Z", status = "TAKEN", takenAt = "2026-10-30T08:03:00Z"), token)
        client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationA, noon, scheduledAt = "2026-10-30T12:00:00Z", status = "MISSED"), token)
        client.sendJson(HttpMethod.Post, "/intakes", intakeBody(medicationB, other, scheduledAt = "2026-10-31T08:00:00Z", status = "MISSED"), token)

        suspend fun ids(query: String): Set<String> =
            client.sendJson(HttpMethod.Get, "/intakes$query", accessToken = token).json()
                .getValue("items").jsonArray.map { it.jsonObject.str("id") }.toSet()

        assertEquals(setOf(morning, noon, other).map { it.toString() }.toSet(), ids(""))
        assertEquals(setOf(morning, noon).map { it.toString() }.toSet(), ids("?medicationId=$medicationA"))
        assertEquals(setOf(noon, other).map { it.toString() }.toSet(), ids("?status=MISSED"))
        assertEquals(setOf(noon).map { it.toString() }.toSet(), ids("?status=MISSED&medicationId=$medicationA"))
        // from inclusivo (08:00 entra) y to exclusivo (31-oct 08:00 no entra).
        assertEquals(setOf(morning, noon).map { it.toString() }.toSet(), ids("?from=2026-10-30T08:00:00Z&to=2026-10-31T08:00:00Z"))
        assertEquals(setOf(other).map { it.toString() }.toSet(), ids("?from=2026-10-31T00:00:00Z"))
    }

    @Test
    fun `filtros invalidos en el listado dan 400 VALIDATION_ERROR con todos los campos`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Get, "/intakes?medicationId=abc&status=taken&from=ayer&to=manana", accessToken = token)
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        val fields = error.getValue("details").jsonArray.map { it.jsonObject.str("field") }
        assertEquals(listOf("medicationId", "status", "from", "to"), fields)
    }

    @Test
    fun `una ruta con un id que no es UUID da 404 NOT_FOUND`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Get, "/intakes/abc", accessToken = token)

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("NOT_FOUND", errorObject(response.bodyAsText()).str("code"))
    }
}
