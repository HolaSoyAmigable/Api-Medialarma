package com.medialarma.api.common

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.yamlList
import com.charleskorn.kaml.yamlMap
import com.charleskorn.kaml.yamlScalar
import com.medialarma.api.errorObject
import com.medialarma.api.jsonOf
import com.medialarma.api.sendJson
import com.medialarma.api.setupApp
import com.medialarma.api.str
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Prueba de contrato (Fase 8): el archivo openapi/documentation.yaml debe describir lo que la API hace de verdad.
 *  (a) el YAML parsea y contiene exactamente los 37 pares método + ruta;
 *  (b) cada ruta existe en la aplicación y su requisito de token coincide;
 *  (c) los estados y los códigos de error observados están declarados en el YAML;
 *  (d) los nombres de campo de las respuestas coinciden con los esquemas del YAML.
 * Se ejecuta contra la aplicación completa con PostgreSQL real, igual que el resto de pruebas de rutas.
 */
class OpenApiContractTest {

    private val expectedOperations = setOf(
        "GET /health",
        "POST /auth/register", "POST /auth/login", "POST /auth/refresh", "POST /auth/logout",
        "GET /users/me", "PUT /users/me", "DELETE /users/me",
        "GET /medications", "POST /medications", "GET /medications/{id}", "PUT /medications/{id}", "DELETE /medications/{id}",
        "GET /schedules", "POST /schedules", "GET /schedules/{id}", "PUT /schedules/{id}", "DELETE /schedules/{id}",
        "GET /intakes", "POST /intakes", "GET /intakes/{id}", "PUT /intakes/{id}", "DELETE /intakes/{id}",
        "GET /stats/adherence",
        // Unidad 4: fotos, vínculo paciente-cuidador, dispositivos para push y contacto.
        "PUT /medications/{id}/photo", "GET /medications/{id}/photo",
        "POST /links/code", "GET /links/caregivers", "DELETE /links/caregivers/{id}",
        "GET /caregiver/patients", "POST /caregiver/patients", "DELETE /caregiver/patients/{id}",
        "GET /caregiver/patients/{id}/adherence", "GET /caregiver/patients/{id}/intakes",
        "POST /devices", "DELETE /devices/{token}",
        "POST /contact",
    )

    private val httpMethods = setOf("get", "post", "put", "delete", "patch", "head", "options")

    // ---------------------------------------------------------------- lectura del YAML

    private val doc: YamlMap by lazy {
        val stream = requireNotNull(javaClass.classLoader.getResourceAsStream("openapi/documentation.yaml")) {
            "No se encontró openapi/documentation.yaml en resources"
        }
        Yaml.default.parseToYamlNode(stream.use { it.readBytes().toString(Charsets.UTF_8) }).yamlMap
    }

    private fun YamlMap.node(key: String): YamlNode = get<YamlNode>(key) ?: error("Falta '$key' en el YAML")

    private fun YamlMap.map(key: String): YamlMap = node(key).yamlMap

    private val operations: Map<String, YamlMap> by lazy {
        buildMap<String, YamlMap> {
            for ((path, item) in doc.map("paths").entries) {
                for ((method, operation) in item.yamlMap.entries) {
                    if (method.content in httpMethods) put("${method.content.uppercase()} ${path.content}", operation.yamlMap)
                }
            }
        }
    }

    private val errorCodes: Map<String, Int> by lazy {
        doc.map("x-errorCodes").entries.entries.associate { (code, status) -> code.content to status.yamlScalar.content.toInt() }
    }

    private fun declaredStatuses(operation: String): Set<String> =
        operations.getValue(operation).map("responses").entries.keys.map { it.content }.toSet()

    private fun schemaProperties(schema: String): Set<String> =
        doc.map("components").map("schemas").map(schema).map("properties").entries.keys.map { it.content }.toSet()

    /** Una operación exige token si declara su propia seguridad o, si no, si la exige el documento. */
    private fun requiresToken(operation: YamlMap): Boolean =
        (operation.get<YamlNode>("security") ?: doc.node("security")).yamlList.items.isNotEmpty()

    // ---------------------------------------------------------------- llamadas a la API

    private class Reply(val status: Int, val text: String) {
        val json: JsonObject get() = Json.parseToJsonElement(text).jsonObject
    }

    private fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject

    private fun JsonObject.array(key: String): JsonArray = getValue(key).jsonArray

    private fun Set<String>.describe() = sorted().joinToString(", ")

    /** Envía la petición y comprueba (c): estado declarado y, si es un error, código con el estado que dice el YAML. */
    private suspend fun io.ktor.client.HttpClient.call(
        method: HttpMethod,
        template: String,
        body: String? = null,
        token: String? = null,
        path: String = template,
    ): Reply {
        val response = sendJson(method, path, body, token)
        val reply = Reply(response.status.value, response.bodyAsText())
        val operation = "${method.value} $template"
        val declared = declaredStatuses(operation)
        assertTrue(
            reply.status.toString() in declared,
            "$operation respondió ${reply.status}, pero el YAML solo declara ${declared.describe()}",
        )
        if (reply.status >= 400) {
            val code = errorObject(reply.text).str("code")
            assertEquals(errorCodes[code], reply.status, "$operation: el código $code no coincide con x-errorCodes")
        }
        return reply
    }

    /** (d): las claves del JSON real son exactamente las propiedades del esquema. */
    private fun assertKeys(schema: String, actual: JsonObject) {
        assertEquals(schemaProperties(schema).sorted(), actual.keys.sorted(), "Campos de $schema")
    }

    // ---------------------------------------------------------------- (a) y (b)

    @Test
    fun `el YAML parsea y declara exactamente los 37 pares metodo y ruta`() {
        assertTrue(doc.node("openapi").yamlScalar.content.startsWith("3.0"))
        assertEquals("/api/v1", doc.node("servers").yamlList[0].yamlMap.node("url").yamlScalar.content)
        assertEquals(expectedOperations, operations.keys)
        assertEquals(37, operations.size)
    }

    @Test
    fun `cada ruta del YAML existe en la aplicacion y su requisito de token coincide`() = testApplication {
        setupApp()
        for ((key, operation) in operations) {
            val (method, template) = key.split(" ", limit = 2)
            val path = template.replace("{id}", UUID.randomUUID().toString()).replace("{token}", "token-de-prueba")

            val response = client.sendJson(HttpMethod.parse(method), path) // sin token y sin cuerpo

            if (requiresToken(operation)) {
                assertEquals(HttpStatusCode.Unauthorized, response.status, "$key exige token en el YAML")
            } else {
                // Sin token ni cuerpo puede dar 200, 400 o 415, pero nunca 404: la ruta tiene que existir.
                assertTrue(response.status != HttpStatusCode.NotFound, "$key no exige token en el YAML y respondió 404")
            }
        }
    }

    @Test
    fun `Swagger UI se sirve en docs sin autenticacion y el contrato en documentation yaml`() = testApplication {
        setupApp()

        val page = client.get("/docs")
        assertEquals(HttpStatusCode.OK, page.status)
        assertEquals(ContentType.Text.Html, page.contentType()?.withoutParameters())
        assertTrue(page.bodyAsText().contains("swagger-ui"))

        val spec = client.get("/docs/documentation.yaml")
        assertEquals(HttpStatusCode.OK, spec.status)
        assertTrue(spec.bodyAsText().startsWith("openapi:"))

        // La documentación vive fuera del prefijo de la API.
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/docs").status)
    }

    // ---------------------------------------------------------------- (c) y (d): recorrido feliz

    @Test
    fun `recorrido feliz - estados y campos coinciden con el YAML`() = testApplication {
        setupApp()
        val medId = UUID.randomUUID()
        val scheduleId = UUID.randomUUID()
        val intakeId = UUID.randomUUID()
        val slot = "2026-10-30T14:00:00Z"

        val register = client.call(
            HttpMethod.Post, "/auth/register",
            jsonOf("email" to "contrato@example.com", "password" to "UnaClaveSegura123", "displayName" to "Oscar", "timezone" to "America/Mexico_City"),
        )
        assertEquals(201, register.status)
        assertKeys("AuthResponse", register.json)
        assertKeys("User", register.json.obj("user"))
        assertKeys("Tokens", register.json.obj("tokens"))

        val login = client.call(HttpMethod.Post, "/auth/login", jsonOf("email" to "contrato@example.com", "password" to "UnaClaveSegura123"))
        assertEquals(200, login.status)
        assertKeys("AuthResponse", login.json)

        val refreshed = client.call(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to login.json.obj("tokens").str("refreshToken")))
        assertEquals(200, refreshed.status)
        assertKeys("Tokens", refreshed.json)
        val token = refreshed.json.str("accessToken")
        val refreshToken = refreshed.json.str("refreshToken")

        val me = client.call(HttpMethod.Get, "/users/me", token = token)
        assertEquals(200, me.status)
        assertKeys("User", me.json)
        val updatedMe = client.call(HttpMethod.Put, "/users/me", jsonOf("displayName" to "Oscar R", "timezone" to "America/Mexico_City"), token)
        assertEquals(200, updatedMe.status)
        assertKeys("User", updatedMe.json)

        val medication = """{"id":"$medId","name":"Paracetamol","dosage":"500 mg","notes":"Tomar despues de comer","startDate":"2026-10-30","endDate":null,"active":true}"""
        val createdMed = client.call(HttpMethod.Post, "/medications", medication, token)
        assertEquals(201, createdMed.status)
        assertKeys("Medication", createdMed.json)
        assertEquals(200, client.call(HttpMethod.Post, "/medications", medication, token).status)
        val medPage = client.call(HttpMethod.Get, "/medications", token = token, path = "/medications?limit=1")
        assertEquals(200, medPage.status)
        assertKeys("MedicationPage", medPage.json)
        assertKeys("Medication", medPage.json.array("items")[0].jsonObject)
        val medGet = client.call(HttpMethod.Get, "/medications/{id}", token = token, path = "/medications/$medId")
        assertKeys("Medication", medGet.json)
        val medPut = client.call(HttpMethod.Put, "/medications/{id}", medication.replace("500 mg", "1 g"), token, "/medications/$medId")
        assertEquals(200, medPut.status)
        assertKeys("Medication", medPut.json)

        val schedule = """{"id":"$scheduleId","medicationId":"$medId","timeOfDay":"08:00","daysOfWeek":[1,2,3,4,5]}"""
        val createdSchedule = client.call(HttpMethod.Post, "/schedules", schedule, token)
        assertEquals(201, createdSchedule.status)
        assertKeys("Schedule", createdSchedule.json)
        val schedulePage = client.call(HttpMethod.Get, "/schedules", token = token, path = "/schedules?medicationId=$medId")
        assertKeys("SchedulePage", schedulePage.json)
        assertKeys("Schedule", schedulePage.json.array("items")[0].jsonObject)
        assertKeys("Schedule", client.call(HttpMethod.Get, "/schedules/{id}", token = token, path = "/schedules/$scheduleId").json)
        val schedulePut = client.call(HttpMethod.Put, "/schedules/{id}", schedule.replace("08:00", "09:00"), token, "/schedules/$scheduleId")
        assertEquals(200, schedulePut.status)
        assertKeys("Schedule", schedulePut.json)

        val intake = """{"id":"$intakeId","medicationId":"$medId","scheduleId":"$scheduleId","scheduledAt":"$slot","status":"TAKEN","takenAt":"2026-10-30T14:05:12Z"}"""
        val createdIntake = client.call(HttpMethod.Post, "/intakes", intake, token)
        assertEquals(201, createdIntake.status)
        assertKeys("Intake", createdIntake.json)
        val intakePage = client.call(HttpMethod.Get, "/intakes", token = token, path = "/intakes?status=TAKEN&from=2026-10-01T00:00:00Z")
        assertKeys("IntakePage", intakePage.json)
        assertKeys("Intake", intakePage.json.array("items")[0].jsonObject)
        assertKeys("Intake", client.call(HttpMethod.Get, "/intakes/{id}", token = token, path = "/intakes/$intakeId").json)
        val skipped = """{"id":"$intakeId","medicationId":"$medId","scheduleId":"$scheduleId","scheduledAt":"$slot","status":"SKIPPED","takenAt":null}"""
        val intakePut = client.call(HttpMethod.Put, "/intakes/{id}", skipped, token, "/intakes/$intakeId")
        assertEquals(200, intakePut.status)
        assertKeys("Intake", intakePut.json)

        val stats = client.call(
            HttpMethod.Get, "/stats/adherence", token = token,
            path = "/stats/adherence?from=2026-10-01T00:00:00Z&to=2026-11-01T00:00:00Z",
        )
        assertEquals(200, stats.status)
        assertKeys("AdherenceReport", stats.json)
        assertKeys("MedicationAdherence", stats.json.array("byMedication")[0].jsonObject)

        assertKeys("Health", client.call(HttpMethod.Get, "/health").json)

        assertEquals(204, client.call(HttpMethod.Delete, "/intakes/{id}", token = token, path = "/intakes/$intakeId").status)
        assertEquals(204, client.call(HttpMethod.Delete, "/schedules/{id}", token = token, path = "/schedules/$scheduleId").status)
        assertEquals(204, client.call(HttpMethod.Delete, "/medications/{id}", token = token, path = "/medications/$medId").status)
        assertEquals(204, client.call(HttpMethod.Post, "/auth/logout", jsonOf("refreshToken" to refreshToken)).status)
        assertEquals(204, client.call(HttpMethod.Delete, "/users/me", token = token).status)
    }

    // ---------------------------------------------------------------- (c) y (d): recorrido de errores

    @Test
    fun `recorrido de errores - estados, codigos y formato coinciden con el YAML`() = testApplication {
        setupApp()
        val register = client.call(
            HttpMethod.Post, "/auth/register",
            jsonOf("email" to "errores@example.com", "password" to "UnaClaveSegura123", "displayName" to "Oscar"),
        )
        val token = register.json.obj("tokens").str("accessToken")
        val medId = UUID.randomUUID()
        val medication = """{"id":"$medId","name":"Ibuprofeno","dosage":"400 mg","startDate":"2026-10-30"}"""
        assertEquals(201, client.call(HttpMethod.Post, "/medications", medication, token).status)

        fun code(reply: Reply) = errorObject(reply.text).str("code")

        // Autenticación
        val duplicated = client.call(
            HttpMethod.Post, "/auth/register",
            jsonOf("email" to "errores@example.com", "password" to "UnaClaveSegura123", "displayName" to "Oscar"),
        )
        assertEquals("EMAIL_ALREADY_EXISTS", code(duplicated))
        val badLogin = client.call(HttpMethod.Post, "/auth/login", jsonOf("email" to "errores@example.com", "password" to "otra-clave-123"))
        assertEquals("INVALID_CREDENTIALS", code(badLogin))
        val badRefresh = client.call(HttpMethod.Post, "/auth/refresh", jsonOf("refreshToken" to "token-inventado"))
        assertEquals("INVALID_REFRESH_TOKEN", code(badRefresh))
        assertEquals("UNAUTHORIZED", code(client.call(HttpMethod.Get, "/users/me")))

        // Validación: el formato completo del error, con details, coincide con el esquema.
        val invalid = client.call(HttpMethod.Post, "/medications", "{}", token)
        assertEquals("VALIDATION_ERROR", code(invalid))
        assertKeys("ErrorBody", errorObject(invalid.text))
        assertKeys("FieldIssue", errorObject(invalid.text).array("details")[0].jsonObject)
        assertEquals("MALFORMED_REQUEST", code(client.call(HttpMethod.Post, "/medications", "no es json {", token)))
        assertEquals("VALIDATION_ERROR", code(client.call(HttpMethod.Get, "/medications", token = token, path = "/medications?limit=0")))
        assertEquals("VALIDATION_ERROR", code(client.call(HttpMethod.Get, "/stats/adherence", token = token)))

        // No encontrado y referencias
        assertEquals("NOT_FOUND", code(client.call(HttpMethod.Get, "/medications/{id}", token = token, path = "/medications/${UUID.randomUUID()}")))
        assertEquals("NOT_FOUND", code(client.call(HttpMethod.Get, "/medications/{id}", token = token, path = "/medications/no-es-un-uuid")))
        val orphanSchedule = """{"id":"${UUID.randomUUID()}","medicationId":"${UUID.randomUUID()}","timeOfDay":"08:00","daysOfWeek":[1]}"""
        assertEquals("INVALID_REFERENCE", code(client.call(HttpMethod.Post, "/schedules", orphanSchedule, token)))

        // Toma duplicada: misma hora para el mismo medicamento con otro id.
        fun intake(id: UUID) = """{"id":"$id","medicationId":"$medId","scheduledAt":"2026-10-30T14:00:00Z","status":"SKIPPED"}"""
        assertEquals(201, client.call(HttpMethod.Post, "/intakes", intake(UUID.randomUUID()), token).status)
        assertEquals("DUPLICATE_INTAKE", code(client.call(HttpMethod.Post, "/intakes", intake(UUID.randomUUID()), token)))

        assertNotNull(errorCodes["INTERNAL_ERROR"])
    }
}
