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

    class NotFound(resource: String = "Recurso") :
        AppException(404, "NOT_FOUND", "$resource no encontrado")

    class Conflict(code: String, message: String) :
        AppException(409, code, message)
}