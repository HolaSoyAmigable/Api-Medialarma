package com.medialarma.api.schedules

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
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Pruebas de las rutas /schedules con la aplicación real y PostgreSQL (Testcontainers). */
class ScheduleRoutesTest {

    private fun scheduleBody(
        medicationId: UUID,
        id: UUID = UUID.randomUUID(),
        time: String = "08:00",
        days: List<Int> = listOf(1, 2, 3, 4, 5),
    ): String = buildJsonObject {
        put("id", id.toString())
        put("medicationId", medicationId.toString())
        put("timeOfDay", time)
        put("daysOfWeek", buildJsonArray { days.forEach { add(it) } })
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

    @Test
    fun `sin token da 401 en todas las rutas de horarios`() = testApplication {
        setupApp()
        val id = UUID.randomUUID()

        listOf(
            HttpMethod.Get to "/schedules",
            HttpMethod.Post to "/schedules",
            HttpMethod.Get to "/schedules/$id",
            HttpMethod.Put to "/schedules/$id",
            HttpMethod.Delete to "/schedules/$id",
        ).forEach { (method, path) ->
            val body = scheduleBody(UUID.randomUUID(), id).takeIf { method != HttpMethod.Get }
            assertEquals(HttpStatusCode.Unauthorized, client.sendJson(method, path, body).status, "$method $path")
        }
    }

    @Test
    fun `POST crea con 201 y repetirlo devuelve 200 con lo guardado`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val id = UUID.randomUUID()

        val first = client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationId, id, "22:30", listOf(5, 1, 3)), token)
        assertEquals(HttpStatusCode.Created, first.status)
        val created = first.json()
        assertEquals(id.toString(), created.str("id"))
        assertEquals(medicationId.toString(), created.str("medicationId"))
        assertEquals("22:30", created.str("timeOfDay"))
        assertEquals(listOf(1, 3, 5), created.getValue("daysOfWeek").jsonArray.map { it.jsonPrimitive.int })
        assertEquals(JsonNull, created.getValue("deletedAt"))

        // Mismo id con otra hora: no se modifica nada, se devuelve lo que ya estaba.
        val again = client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationId, id, "09:00"), token)
        assertEquals(HttpStatusCode.OK, again.status)
        assertEquals("22:30", again.json().str("timeOfDay"))

        val list = client.sendJson(HttpMethod.Get, "/schedules", accessToken = token).json()
        assertEquals(1, list.getValue("items").jsonArray.size)
    }

    @Test
    fun `un medicamento inexistente o de otro usuario da 400 INVALID_REFERENCE`() = testApplication {
        setupApp()
        val owner = client.registerUser(email = "dueno@example.com").accessToken()
        val other = client.registerUser(email = "otro@example.com").accessToken()
        val ownersMedication = client.createMedication(owner)

        for (medicationId in listOf(UUID.randomUUID(), ownersMedication)) {
            val response = client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationId), other)

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals("INVALID_REFERENCE", errorObject(response.bodyAsText()).str("code"))
        }
    }

    @Test
    fun `un cuerpo invalido da 400 VALIDATION_ERROR con los campos señalados`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)

        val response = client.sendJson(
            HttpMethod.Post,
            "/schedules",
            scheduleBody(medicationId, time = "25:00", days = listOf(0, 0)),
            token,
        )
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        val fields = error.getValue("details").jsonArray.map { it.jsonObject.str("field") }
        assertEquals(listOf("timeOfDay", "daysOfWeek"), fields)
    }

    @Test
    fun `el decimotercer horario de un medicamento da 409 QUOTA_EXCEEDED`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val otherMedicationId = client.createMedication(token)

        repeat(ScheduleRules.MAX_PER_MEDICATION) {
            val response = client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationId), token)
            assertEquals(HttpStatusCode.Created, response.status)
        }

        val blocked = client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationId), token)
        assertEquals(HttpStatusCode.Conflict, blocked.status)
        assertEquals("QUOTA_EXCEEDED", errorObject(blocked.bodyAsText()).str("code"))

        // Otro medicamento del mismo usuario tiene su propio cupo.
        val other = client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(otherMedicationId), token)
        assertEquals(HttpStatusCode.Created, other.status)
    }

    @Test
    fun `GET por id, PUT y DELETE funcionan sobre un horario propio`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val id = UUID.randomUUID()
        val created = client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationId, id), token).json()

        val fetched = client.sendJson(HttpMethod.Get, "/schedules/$id", accessToken = token)
        assertEquals(HttpStatusCode.OK, fetched.status)
        assertEquals("08:00", fetched.json().str("timeOfDay"))

        val updated = client.sendJson(HttpMethod.Put, "/schedules/$id", scheduleBody(medicationId, id, "21:15", listOf(6, 7)), token)
        assertEquals(HttpStatusCode.OK, updated.status)
        val updatedJson = updated.json()
        assertEquals("21:15", updatedJson.str("timeOfDay"))
        assertEquals(listOf(6, 7), updatedJson.getValue("daysOfWeek").jsonArray.map { it.jsonPrimitive.int })
        assertEquals(created.str("createdAt"), updatedJson.str("createdAt"))

        // Borrar dos veces: las dos terminan en 204 (DELETE idempotente).
        assertEquals(HttpStatusCode.NoContent, client.sendJson(HttpMethod.Delete, "/schedules/$id", accessToken = token).status)
        assertEquals(HttpStatusCode.NoContent, client.sendJson(HttpMethod.Delete, "/schedules/$id", accessToken = token).status)
        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Get, "/schedules/$id", accessToken = token).status)

        val withDeleted = client.sendJson(HttpMethod.Get, "/schedules?includeDeleted=true", accessToken = token).json()
        val item = withDeleted.getValue("items").jsonArray.single().jsonObject
        assertNotEquals(JsonNull, item.getValue("deletedAt"))
    }

    @Test
    fun `un PUT no puede cambiar el medicamento del horario`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val otherMedicationId = client.createMedication(token)
        val id = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationId, id), token)

        val response = client.sendJson(HttpMethod.Put, "/schedules/$id", scheduleBody(otherMedicationId, id, "10:00"), token)
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        assertEquals("medicationId", error.getValue("details").jsonArray.single().jsonObject.str("field"))
        // El horario sigue igual y en su medicamento.
        val stored = client.sendJson(HttpMethod.Get, "/schedules/$id", accessToken = token).json()
        assertEquals("08:00", stored.str("timeOfDay"))
        assertEquals(medicationId.toString(), stored.str("medicationId"))
    }

    @Test
    fun `un usuario no puede ver ni tocar horarios de otro y recibe 404`() = testApplication {
        setupApp()
        val owner = client.registerUser(email = "dueno@example.com").accessToken()
        val intruder = client.registerUser(email = "intruso@example.com").accessToken()
        val medicationId = client.createMedication(owner)
        val id = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationId, id), owner)

        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Get, "/schedules/$id", accessToken = intruder).status)
        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Put, "/schedules/$id", scheduleBody(medicationId, id, "10:00"), intruder).status)
        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Delete, "/schedules/$id", accessToken = intruder).status)
        val intruderList = client.sendJson(HttpMethod.Get, "/schedules?includeDeleted=true", accessToken = intruder).json()
        assertEquals(0, intruderList.getValue("items").jsonArray.size)

        val original = client.sendJson(HttpMethod.Get, "/schedules/$id", accessToken = owner).json()
        assertEquals("08:00", original.str("timeOfDay"))
        assertEquals(JsonNull, original.getValue("deletedAt"))
    }

    @Test
    fun `borrar el medicamento borra sus horarios y la sincronizacion los reporta`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token)
        val id = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationId, id), token)

        assertEquals(HttpStatusCode.NoContent, client.sendJson(HttpMethod.Delete, "/medications/$medicationId", accessToken = token).status)

        val visible = client.sendJson(HttpMethod.Get, "/schedules", accessToken = token).json()
        assertEquals(0, visible.getValue("items").jsonArray.size)
        // La app se entera de la baja con includeDeleted y puede cancelar la alarma local.
        val sync = client.sendJson(HttpMethod.Get, "/schedules?includeDeleted=true", accessToken = token).json()
        val item = sync.getValue("items").jsonArray.single().jsonObject
        assertEquals(id.toString(), item.str("id"))
        assertNotEquals(JsonNull, item.getValue("deletedAt"))
    }

    @Test
    fun `el filtro medicationId devuelve solo los horarios de ese medicamento`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationA = client.createMedication(token)
        val medicationB = client.createMedication(token)
        val a = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationA, a), token)
        client.sendJson(HttpMethod.Post, "/schedules", scheduleBody(medicationB), token)

        val all = client.sendJson(HttpMethod.Get, "/schedules", accessToken = token).json()
        val onlyA = client.sendJson(HttpMethod.Get, "/schedules?medicationId=$medicationA", accessToken = token).json()

        assertEquals(2, all.getValue("items").jsonArray.size)
        assertEquals(a.toString(), onlyA.getValue("items").jsonArray.single().jsonObject.str("id"))
    }

    @Test
    fun `un medicationId invalido en el listado da 400 VALIDATION_ERROR`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Get, "/schedules?medicationId=abc", accessToken = token)
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        assertEquals("medicationId", error.getValue("details").jsonArray.single().jsonObject.str("field"))
    }

    @Test
    fun `una ruta con un id que no es UUID da 404 NOT_FOUND`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Get, "/schedules/abc", accessToken = token)

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("NOT_FOUND", errorObject(response.bodyAsText()).str("code"))
    }
}
