package com.medialarma.api.medications

import com.medialarma.api.accessToken
import com.medialarma.api.errorObject
import com.medialarma.api.json
import com.medialarma.api.jsonOf
import com.medialarma.api.registerUser
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Pruebas de las rutas /medications con la aplicación real y PostgreSQL (Testcontainers). */
class MedicationRoutesTest {

    private fun medicationBody(id: UUID = UUID.randomUUID(), name: String = "Paracetamol") = jsonOf(
        "id" to id.toString(),
        "name" to name,
        "dosage" to "500 mg",
        "startDate" to "2026-10-30",
    )

    @Test
    fun `sin token da 401 en todas las rutas de medicamentos`() = testApplication {
        setupApp()
        val id = UUID.randomUUID()

        listOf(
            HttpMethod.Get to "/medications",
            HttpMethod.Post to "/medications",
            HttpMethod.Get to "/medications/$id",
            HttpMethod.Put to "/medications/$id",
            HttpMethod.Delete to "/medications/$id",
        ).forEach { (method, path) ->
            val response = client.sendJson(method, path, medicationBody(id).takeIf { method != HttpMethod.Get })
            assertEquals(HttpStatusCode.Unauthorized, response.status, "$method $path")
        }
    }

    @Test
    fun `POST crea con 201 y repetirlo devuelve 200 con lo guardado`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val id = UUID.randomUUID()

        val first = client.sendJson(HttpMethod.Post, "/medications", medicationBody(id), token)
        assertEquals(HttpStatusCode.Created, first.status)
        val created = first.json()
        assertEquals(id.toString(), created.str("id"))
        assertEquals("Paracetamol", created.str("name"))
        // El contrato muestra los nulos de forma explícita.
        assertEquals(JsonNull, created.getValue("notes"))
        assertEquals(JsonNull, created.getValue("endDate"))
        assertEquals(JsonNull, created.getValue("deletedAt"))

        // Mismo id con otro nombre: no se modifica nada, se devuelve lo que ya estaba.
        val again = client.sendJson(HttpMethod.Post, "/medications", medicationBody(id, name = "Otro nombre"), token)
        assertEquals(HttpStatusCode.OK, again.status)
        val repeated = again.json()
        assertEquals("Paracetamol", repeated.str("name"))
        assertEquals(created.str("createdAt"), repeated.str("createdAt"))

        val list = client.sendJson(HttpMethod.Get, "/medications", accessToken = token).json()
        assertEquals(1, list.getValue("items").jsonArray.size)
    }

    @Test
    fun `un cuerpo invalido da 400 VALIDATION_ERROR con los campos señalados`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(
            HttpMethod.Post,
            "/medications",
            jsonOf("id" to "no-es-uuid", "name" to "", "dosage" to "500 mg", "startDate" to "2026-02-30"),
            token,
        )
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        val fields = error.getValue("details").jsonArray.map { it.jsonObject.str("field") }
        assertEquals(listOf("id", "name", "startDate"), fields)
    }

    @Test
    fun `GET por id, PUT y DELETE funcionan sobre un medicamento propio`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val id = UUID.randomUUID()
        val created = client.sendJson(HttpMethod.Post, "/medications", medicationBody(id), token).json()

        val fetched = client.sendJson(HttpMethod.Get, "/medications/$id", accessToken = token)
        assertEquals(HttpStatusCode.OK, fetched.status)
        assertEquals("Paracetamol", fetched.json().str("name"))

        val updated = client.sendJson(HttpMethod.Put, "/medications/$id", medicationBody(id, name = "Ibuprofeno"), token)
        assertEquals(HttpStatusCode.OK, updated.status)
        val updatedJson = updated.json()
        assertEquals("Ibuprofeno", updatedJson.str("name"))
        assertEquals(created.str("createdAt"), updatedJson.str("createdAt"))

        // Borrar dos veces: las dos terminan en 204 (DELETE idempotente).
        assertEquals(HttpStatusCode.NoContent, client.sendJson(HttpMethod.Delete, "/medications/$id", accessToken = token).status)
        assertEquals(HttpStatusCode.NoContent, client.sendJson(HttpMethod.Delete, "/medications/$id", accessToken = token).status)

        // Ya borrado: 404 al consultarlo y no aparece en el listado normal.
        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Get, "/medications/$id", accessToken = token).status)
        val visible = client.sendJson(HttpMethod.Get, "/medications", accessToken = token).json()
        assertEquals(0, visible.getValue("items").jsonArray.size)

        // Con includeDeleted sí aparece, marcado con deletedAt.
        val withDeleted = client.sendJson(HttpMethod.Get, "/medications?includeDeleted=true", accessToken = token).json()
        val item = withDeleted.getValue("items").jsonArray.single().jsonObject
        assertNotEquals(JsonNull, item.getValue("deletedAt"))
    }

    @Test
    fun `un usuario no puede ver ni tocar medicamentos de otro y recibe 404`() = testApplication {
        setupApp()
        val owner = client.registerUser(email = "dueno@example.com").accessToken()
        val intruder = client.registerUser(email = "intruso@example.com").accessToken()
        val id = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/medications", medicationBody(id), owner)

        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Get, "/medications/$id", accessToken = intruder).status)
        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Put, "/medications/$id", medicationBody(id, name = "Hackeado"), intruder).status)
        assertEquals(HttpStatusCode.NotFound, client.sendJson(HttpMethod.Delete, "/medications/$id", accessToken = intruder).status)

        val intruderList = client.sendJson(HttpMethod.Get, "/medications?includeDeleted=true", accessToken = intruder).json()
        assertEquals(0, intruderList.getValue("items").jsonArray.size)

        // El dueño sigue viendo su medicamento intacto.
        val original = client.sendJson(HttpMethod.Get, "/medications/$id", accessToken = owner).json()
        assertEquals("Paracetamol", original.str("name"))
        assertEquals(JsonNull, original.getValue("deletedAt"))
    }

    @Test
    fun `un POST con el id de otro usuario da 409 ID_ALREADY_EXISTS`() = testApplication {
        setupApp()
        val owner = client.registerUser(email = "dueno@example.com").accessToken()
        val other = client.registerUser(email = "otro@example.com").accessToken()
        val id = UUID.randomUUID()
        client.sendJson(HttpMethod.Post, "/medications", medicationBody(id), owner)

        val response = client.sendJson(HttpMethod.Post, "/medications", medicationBody(id), other)

        assertEquals(HttpStatusCode.Conflict, response.status)
        assertEquals("ID_ALREADY_EXISTS", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `una ruta con un id que no es UUID da 404 NOT_FOUND`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Get, "/medications/abc", accessToken = token)

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("NOT_FOUND", errorObject(response.bodyAsText()).str("code"))
    }

    @Test
    fun `el listado se recorre con cursores sin repetir ni omitir`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()
        val ids = (1..5).map { UUID.randomUUID() }
        ids.forEachIndexed { index, id ->
            client.sendJson(HttpMethod.Post, "/medications", medicationBody(id, name = "Med $index"), token)
        }

        val seen = mutableListOf<String>()
        var cursor: String? = null
        var pages = 0
        do {
            val suffix = cursor?.let { "&cursor=$it" }.orEmpty()
            val page = client.sendJson(HttpMethod.Get, "/medications?limit=2$suffix", accessToken = token).json()
            page.getValue("items").jsonArray.forEach { seen += it.jsonObject.str("id") }
            cursor = page.getValue("nextCursor").takeIf { it != JsonNull }?.let { page.str("nextCursor") }
            pages++
        } while (cursor != null && pages < 10)

        assertEquals(3, pages)
        assertEquals(ids.map { it.toString() }.toSet(), seen.toSet())
        assertEquals(5, seen.size)
    }

    @Test
    fun `parametros de listado invalidos dan 400 VALIDATION_ERROR`() = testApplication {
        setupApp()
        val token = client.registerUser().accessToken()

        val response = client.sendJson(HttpMethod.Get, "/medications?limit=0&cursor=basura", accessToken = token)
        val error = errorObject(response.bodyAsText())

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("VALIDATION_ERROR", error.str("code"))
        val fields = error.getValue("details").jsonArray.map { it.jsonObject.str("field") }
        assertTrue("limit" in fields && "cursor" in fields)
    }
}
