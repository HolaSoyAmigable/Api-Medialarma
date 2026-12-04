package com.medialarma.api

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Prefijo de todas las rutas de la API. */
const val API = "/api/v1"

// Deben coincidir con los valores de testConfig() en TestSupport.kt.
const val TEST_JWT_SECRET = "test-secret-test-secret-test-secret-123"
const val TEST_JWT_ISSUER = "test-issuer"
const val TEST_JWT_AUDIENCE = "test-audience"

/** Construye un cuerpo JSON de campos de texto sin tener que escapar comillas a mano. */
fun jsonOf(vararg fields: Pair<String, String>): String =
    buildJsonObject { fields.forEach { (key, value) -> put(key, value) } }.toString()

fun registerBody(
    email: String = "oscar@example.com",
    password: String = "UnaClaveSegura123",
    displayName: String = "Oscar",
    timezone: String = "America/Mexico_City",
): String = jsonOf(
    "email" to email,
    "password" to password,
    "displayName" to displayName,
    "timezone" to timezone,
)

/** Envía una petición a la API (agrega el prefijo /api/v1) con cuerpo JSON y token opcionales. */
suspend fun HttpClient.sendJson(
    method: HttpMethod,
    path: String,
    body: String? = null,
    accessToken: String? = null,
): HttpResponse = request("$API$path") {
    this.method = method
    if (accessToken != null) header(HttpHeaders.Authorization, "Bearer $accessToken")
    if (body != null) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }
}

suspend fun HttpResponse.json(): JsonObject = Json.parseToJsonElement(bodyAsText()).jsonObject

fun JsonObject.str(key: String): String = getValue(key).jsonPrimitive.content

/** Registra un usuario y devuelve la respuesta completa ({user, tokens}). Falla si no se pudo crear. */
suspend fun HttpClient.registerUser(
    email: String = "oscar@example.com",
    password: String = "UnaClaveSegura123",
    displayName: String = "Oscar",
): JsonObject {
    val response = sendJson(HttpMethod.Post, "/auth/register", registerBody(email, password, displayName))
    check(response.status == HttpStatusCode.Created) { "El registro falló con ${response.status}" }
    return response.json()
}

/** Atajos para respuestas de registro o login, donde los tokens vienen dentro de "tokens". */
fun JsonObject.accessToken(): String = getValue("tokens").jsonObject.str("accessToken")

fun JsonObject.refreshToken(): String = getValue("tokens").jsonObject.str("refreshToken")