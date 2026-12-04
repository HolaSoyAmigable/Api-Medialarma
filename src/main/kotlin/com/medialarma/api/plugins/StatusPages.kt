package com.medialarma.api.plugins

import com.medialarma.api.common.AppException
import com.medialarma.api.common.ErrorBody
import com.medialarma.api.common.ErrorResponse
import com.medialarma.api.common.FieldIssue
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.callid.callId
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.respond
import kotlinx.serialization.SerializationException
import kotlin.coroutines.cancellation.CancellationException

fun Application.configureStatusPages() {
    install(StatusPages) {
        // Errores de dominio lanzados por servicios y repositorios.
        exception<AppException> { call, cause ->
            call.respondError(cause.status, cause.code, cause.message.orEmpty(), cause.details)
        }

        // JSON malformado o que no se puede convertir al DTO.
        exception<BadRequestException> { call, _ ->
            call.respondError(400, "MALFORMED_REQUEST", "El cuerpo de la petición no es un JSON válido")
        }
        exception<SerializationException> { call, _ ->
            call.respondError(400, "MALFORMED_REQUEST", "El cuerpo de la petición no es un JSON válido")
        }

        // Content-Type distinto de application/json.
        exception<UnsupportedMediaTypeException> { call, _ ->
            call.respondError(415, "UNSUPPORTED_MEDIA_TYPE", "Se esperaba Content-Type: application/json")
        }
        // Ktor 3.6 lanza esta excepción cuando ningún convertidor acepta el Content-Type recibido.
        exception<CannotTransformContentToTypeException> { call, _ ->
            call.respondError(415, "UNSUPPORTED_MEDIA_TYPE", "Se esperaba Content-Type: application/json")
        }

        // Ruta inexistente.
        status(HttpStatusCode.NotFound) { call, _ ->
            call.respondError(404, "NOT_FOUND", "Recurso no encontrado")
        }

        // Límite de peticiones superado (lo responde el plugin RateLimit).
        status(HttpStatusCode.TooManyRequests) { call, _ ->
            call.respondError(429, "RATE_LIMITED", "Demasiadas peticiones, inténtalo de nuevo en un momento")
        }

        // Cualquier otra cosa: se registra con su traza y el cliente nunca ve detalles internos.
        exception<Throwable> { call, cause ->
            if (cause is CancellationException) throw cause
            call.application.log.error("Error no controlado [requestId=${call.callId}]", cause.withoutMessages())
            call.respondError(500, "INTERNAL_ERROR", "Error interno del servidor")
        }
    }
}

private suspend fun ApplicationCall.respondError(
    status: Int,
    code: String,
    message: String,
    details: List<FieldIssue>? = null,
) {
    respond(
        HttpStatusCode.fromValue(status),
        ErrorResponse(ErrorBody(code, message, details, callId ?: "unknown")),
    )
}