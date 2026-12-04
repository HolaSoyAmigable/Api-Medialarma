package com.medialarma.api.plugins

import io.ktor.http.ContentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import kotlinx.serialization.json.Json

// El contrato (6.1) pide Content-Type: application/json; charset=utf-8. Ktor 3 solo añade charset a text/*,
// así que se registra el tipo ya con su charset. Las peticiones no se ven afectadas: Ktor compara el
// Content-Type recibido con este tipo sin parámetros, y un application/json a secas sigue valiendo.
private val JSON_UTF8 = ContentType.Application.Json.withParameter("charset", "utf-8")

fun Application.configureSerialization() {
    install(ContentNegotiation) {
        json(
            Json {
                // El contrato pide ignorar campos desconocidos en las peticiones.
                ignoreUnknownKeys = true
                // Se dejan los valores por defecto: encodeDefaults = false y explicitNulls = true.
                // Efecto: un campo nullable SIN valor por defecto se envía como null
                // (por ejemplo "endDate": null), y uno CON valor por defecto null se omite.
            },
            contentType = JSON_UTF8,
        )
    }
}
