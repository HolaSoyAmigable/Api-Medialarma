package com.medialarma.api.common

import kotlinx.serialization.Serializable

/**
 * Formato uniforme de errores: {"error": {"code", "message", "details?", "requestId"}}.
 * `details` vale null por defecto y kotlinx.serialization no escribe los valores
 * por defecto, así que solo aparece en errores de validación.
 */
@Serializable
data class ErrorResponse(val error: ErrorBody)

@Serializable
data class ErrorBody(
    val code: String,
    val message: String,
    val details: List<FieldIssue>? = null,
    val requestId: String,
)