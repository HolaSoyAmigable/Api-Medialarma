package com.medialarma.api.common

import kotlinx.serialization.Serializable

@Serializable
data class FieldIssue(val field: String, val issue: String)

/**
 * Errores de dominio. Los servicios lanzan estas excepciones y StatusPages las
 * convierte en la respuesta JSON uniforme. No depende de Ktor a propósito.
 */
sealed class AppException(
    val status: Int,
    val code: String,
    message: String,
    val details: List<FieldIssue>? = null,
) : RuntimeException(message) {

    class Validation(details: List<FieldIssue>) :
        AppException(400, "VALIDATION_ERROR", "Datos inválidos", details)

    class BadRequest(code: String, message: String) :
        AppException(400, code, message)

    class Unauthorized(code: String = "UNAUTHORIZED", message: String = "No autenticado") :
        AppException(401, code, message)

    /** El usuario está autenticado, pero su rol no permite la operación (por ejemplo, un paciente en /caregiver). */
    class Forbidden(code: String = "FORBIDDEN_ROLE", message: String) :
        AppException(403, code, message)

    class PayloadTooLarge(code: String, message: String) :
        AppException(413, code, message)

    class UnsupportedMediaType(message: String) :
        AppException(415, "UNSUPPORTED_MEDIA_TYPE", message)

    class NotFound(resource: String = "Recurso") :
        AppException(404, "NOT_FOUND", "$resource no encontrado")

    class Conflict(code: String, message: String) :
        AppException(409, code, message)
}