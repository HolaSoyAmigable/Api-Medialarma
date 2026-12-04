package com.medialarma.api.plugins

import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.defaultheaders.DefaultHeaders

// Ktor no trae una constante para esta cabecera.
private const val X_CONTENT_TYPE_OPTIONS = "X-Content-Type-Options"

/**
 * Cabeceras de seguridad de toda respuesta (sección 6.8 del contrato); X-Request-Id ya la agrega CallId.
 *
 * DefaultHeaders es el plugin de Ktor que añade cabeceras fijas a cada respuesta: las que se declaran aquí
 * y, además, Date y Server. Actúa al responder, así que también cubre los errores (400, 401, 404, 415, 429,
 * 500) y las respuestas sin cuerpo (204). Si una ruta ya puso una de estas cabeceras, no la pisa.
 */
fun Application.configureSecurityHeaders() {
    install(DefaultHeaders) {
        // Los datos de medicación son privados: ni el navegador ni un proxy deben guardar copias.
        header(HttpHeaders.CacheControl, "no-store")
        // El cliente debe respetar el Content-Type declarado y no intentar adivinar el tipo del contenido.
        header(X_CONTENT_TYPE_OPTIONS, "nosniff")
    }
}
