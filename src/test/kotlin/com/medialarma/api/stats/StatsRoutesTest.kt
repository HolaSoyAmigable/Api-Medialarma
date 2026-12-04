package com.medialarma.api.stats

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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** Pruebas de GET /stats/adherence con la aplicación real y PostgreSQL (Testcontainers). */
class StatsRoutesTest {

    private val month = "/stats/adherence?from=2026-10-01T00:00:00Z&to=2026-11-01T00:00:00Z"

    private suspend fun HttpClient.createMedication(token: String, name: String): UUID {
        val id = UUID.randomUUID()
        val response = sendJson(
            HttpMethod.Post,
            "/medications",
            jsonOf("id" to id.toString(), "name" to name, "dosage" to "500 mg", "startDate" to "2026-10-01"),
            token,
        )
        check(response.status == HttpStatusCode.Created) { "No se pudo crear el medicamento: ${response.status}" }
        return id
    }

    /** Registra una toma el [day] de octubre de 2026 a la [hour] (UTC). Devuelve su id. */
    private suspend fun HttpClient.addIntake(token: String, medicationId: UUID, status: String, day: Int, hour: Int = 8): UUID {
        val id = UUID.randomUUID()
        val scheduledAt = "2026-10-%02dT%02d:00:00Z".format(day, hour)
        val body = buildJsonObject {
            put("id", id.toString())
            put("medicationId", medicationId.toString())
            put("scheduledAt", scheduledAt)
            put("status", status)
            put("takenAt", if (status == "TAKEN") "2026-10-%02dT%02d:05:00Z".format(day, hour) else null)
        }.toString()
        val response = sendJson(HttpMethod.Post, "/intakes", body, token)
        check(response.status == HttpStatusCode.Created) { "No se pudo registrar la toma: ${response.status}" }
        return id
    }

    @Test
    fun `sin token da 401`() = testApplication {
        setupApp()

        val response = client.sendJson(HttpMethod.Get, month)

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `calcula totales, porcentaje y desglose por medicamento ordenado por nombre`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val paracetamol = client.createMedication(token, "Paracetamol")
        val aspirin = client.createMedication(token, "Aspirina")
        client.addIntake(token, paracetamol, "TAKEN", day = 1)
        client.addIntake(token, paracetamol, "TAKEN", day = 2)
        client.addIntake(token, paracetamol, "SKIPPED", day = 3)
        client.addIntake(token, paracetamol, "MISSED", day = 4)
        client.addIntake(token, aspirin, "TAKEN", day = 1)

        val response = client.sendJson(HttpMethod.Get, month, accessToken = token)
        assertEquals(HttpStatusCode.OK, response.status)
        val stats = response.json()

        assertEquals("2026-10-01T00:00:00Z", stats.str("from"))
        assertEquals("2026-11-01T00:00:00Z", stats.str("to"))
        assertEquals(5, stats.getValue("total").jsonPrimitive.int)
        assertEquals(3, stats.getValue("taken").jsonPrimitive.int)
        assertEquals(1, stats.getValue("skipped").jsonPrimitive.int)
        assertEquals(1, stats.getValue("missed").jsonPrimitive.int)
        assertEquals(60.0, stats.getValue("adherencePercent").jsonPrimitive.double)

        val medications = stats.getValue("byMedication").jsonArray.map { it.jsonObject }
        assertEquals(listOf("Aspirina", "Paracetamol"), medications.map { it.str("name") })
        val aspirinStats = medications[0]
        assertEquals(aspirin.toString(), aspirinStats.str("medicationId"))
        assertEquals(1, aspirinStats.getValue("total").jsonPrimitive.int)
        assertEquals(1, aspirinStats.getValue("taken").jsonPrimitive.int)
        assertEquals(100.0, aspirinStats.getValue("adherencePercent").jsonPrimitive.double)
        val paracetamolStats = medications[1]
        assertEquals(paracetamol.toString(), paracetamolStats.str("medicationId"))
        assertEquals(4, paracetamolStats.getValue("total").jsonPrimitive.int)
        assertEquals(2, paracetamolStats.getValue("taken").jsonPrimitive.int)
        assertEquals(50.0, paracetamolStats.getValue("adherencePercent").jsonPrimitive.double)
    }

    @Test
    fun `sin tomas el total es cero, el porcentaje es null y la lista esta vacia`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val stats = client.sendJson(HttpMethod.Get, month, accessToken = token).json()

        assertEquals(0, stats.getValue("total").jsonPrimitive.int)
        assertEquals(0, stats.getValue("taken").jsonPrimitive.int)
        assertEquals(JsonNull, stats.getValue("adherencePercent"))
        assertEquals(0, stats.getValue("byMedication").jsonArray.size)
    }

    @Test
    fun `el rango limita las tomas contadas y las borradas no cuentan`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token, "Paracetamol")
        client.addIntake(token, medicationId, "TAKEN", day = 10, hour = 8)
        client.addIntake(token, medicationId, "MISSED", day = 11, hour = 8)
        val toDelete = client.addIntake(token, medicationId, "MISSED", day = 12, hour = 8)
        client.sendJson(HttpMethod.Delete, "/intakes/$toDelete", accessToken = token)

        // [10 08:00, 11 08:00): solo la del 10 (to es exclusivo); la borrada del 12 no entra en ningun rango.
        val narrow = client.sendJson(
            HttpMethod.Get,
            "/stats/adherence?from=2026-10-10T08:00:00Z&to=2026-10-11T08:00:00Z",
            accessToken = token,
        ).json()
        assertEquals(1, narrow.getValue("total").jsonPrimitive.int)
        assertEquals(100.0, narrow.getValue("adherencePercent").jsonPrimitive.double)

        val wide = client.sendJson(HttpMethod.Get, month, accessToken = token).json()
        assertEquals(2, wide.getValue("total").jsonPrimitive.int)
        assertEquals(50.0, wide.getValue("adherencePercent").jsonPrimitive.double)
    }

    @Test
    fun `un usuario solo ve sus propias estadisticas`() = testApplication {
        setupApp()
        val owner = client.registerUser(email = "dueno@example.com").accessToken()
        val other = client.registerUser(email = "otro@example.com").accessToken()
        val medicationId = client.createMedication(owner, "Paracetamol")
        client.addIntake(owner, medicationId, "TAKEN", day = 1)

        val ownStats = client.sendJson(HttpMethod.Get, month, accessToken = owner).json()
        val otherStats = client.sendJson(HttpMethod.Get, month, accessToken = other).json()

        assertEquals(1, ownStats.getValue("total").jsonPrimitive.int)
        assertEquals(0, otherStats.getValue("total").jsonPrimitive.int)
        assertEquals(0, otherStats.getValue("byMedication").jsonArray.size)
    }

    @Test
    fun `las tomas de un medicamento borrado siguen contando`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val medicationId = client.createMedication(token, "Paracetamol")
        client.addIntake(token, medicationId, "TAKEN", day = 1)
        client.sendJson(HttpMethod.Delete, "/medications/$medicationId", accessToken = token)

        val stats = client.sendJson(HttpMethod.Get, month, accessToken = token).json()

        assertEquals(1, stats.getValue("total").jsonPrimitive.int)
        assertEquals("Paracetamol", stats.getValue("byMedication").jsonArray.single().jsonObject.str("name"))
    }

    @Test
    fun `sin from ni to da 400 VALIDATION_ERROR con los dos campos`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Get, "/stats/adherence", accessToken = token)
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        assertEquals(listOf("from", "to"), error.getValue("details").jsonArray.map { it.jsonObject.str("field") })
    }

    @Test
    fun `instantes invalidos, rango al reves o de mas de 366 dias dan 400 VALIDATION_ERROR`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val invalidRanges = mapOf(
            "?from=ayer&to=2026-11-01T00:00:00Z" to "from",
            "?from=2026-10-01T00:00:00Z&to=manana" to "to",
            "?from=2026-11-01T00:00:00Z&to=2026-10-01T00:00:00Z" to "to",
            "?from=2026-01-01T00:00:00Z&to=2027-01-03T00:00:00Z" to "to",
        )
        for ((query, field) in invalidRanges) {
            val response = client.sendJson(HttpMethod.Get, "/stats/adherence$query", accessToken = token)
            val error = errorObject(response.bodyAsText())

            assertEquals(HttpStatusCode.BadRequest, response.status, query)
            assertEquals("VALIDATION_ERROR", error.str("code"), query)
            assertEquals(field, error.getValue("details").jsonArray.single().jsonObject.str("field"), query)
        }

        // 366 dias exactos si se acepta.
        val ok = client.sendJson(HttpMethod.Get, "/stats/adherence?from=2026-01-01T00:00:00Z&to=2027-01-02T00:00:00Z", accessToken = token)
        assertEquals(HttpStatusCode.OK, ok.status)
    }
}
