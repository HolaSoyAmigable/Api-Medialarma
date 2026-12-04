package com.medialarma.api.schedules

import com.medialarma.api.common.Validator
import com.medialarma.api.common.toUuidOrNull
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Cuerpo de POST y PUT /schedules. En POST, id y medicationId son obligatorios; en PUT son opcionales y,
 * si vienen, el id debe coincidir con el de la ruta y medicationId con el del horario guardado.
 * Los valores por defecto hacen que un campo ausente dé VALIDATION_ERROR (con el campo señalado).
 */
@Serializable
data class ScheduleRequest(
    val id: String? = null,
    val medicationId: String? = null,
    val timeOfDay: String = "",
    val daysOfWeek: List<Int> = emptyList(),
)

// Sin valores por defecto: así deletedAt (null) sí aparece en el JSON, como pide el contrato.
@Serializable
data class ScheduleResponse(
    val id: String,
    val medicationId: String,
    val timeOfDay: String,
    val daysOfWeek: List<Int>,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
)

fun Schedule.toResponse() = ScheduleResponse(
    id = id.toString(),
    medicationId = medicationId.toString(),
    timeOfDay = ScheduleRules.formatTime(timeOfDay),
    daysOfWeek = daysOfWeek,
    createdAt = createdAt.toString(),
    updatedAt = updatedAt.toString(),
    deletedAt = deletedAt?.toString(),
)

fun ScheduleRequest.validateForCreate(): NewSchedule {
    val validator = Validator()
    val scheduleId = id?.toUuidOrNull()
    val medicationUuid = medicationId?.toUuidOrNull()
    validator.field("id", requiredUuidIssue(id, scheduleId))
    validator.field("medicationId", requiredUuidIssue(medicationId, medicationUuid))
    val input = validateInput(validator)
    validator.throwIfInvalid()
    // Si llegamos aquí no hubo problemas, así que todo lo anterior es válido.
    return NewSchedule(requireNotNull(scheduleId), requireNotNull(medicationUuid), requireNotNull(input))
}

fun ScheduleRequest.validateForUpdate(pathId: UUID): ScheduleUpdate {
    val validator = Validator()
    if (id != null) {
        val bodyId = id.toUuidOrNull()
        validator.field(
            "id",
            when {
                bodyId == null -> "Debe ser un UUID válido"
                bodyId != pathId -> "Debe coincidir con el id de la ruta"
                else -> null
            },
        )
    }
    val medicationUuid = medicationId?.toUuidOrNull()
    if (medicationId != null && medicationUuid == null) {
        validator.field("medicationId", "Debe ser un UUID válido")
    }
    val input = validateInput(validator)
    validator.throwIfInvalid()
    return ScheduleUpdate(requireNotNull(input), medicationUuid)
}

private fun requiredUuidIssue(raw: String?, parsed: UUID?): String? = when {
    raw.isNullOrBlank() -> "Es obligatorio"
    parsed == null -> "Debe ser un UUID válido"
    else -> null
}

/** Valida y normaliza hora y días. Devuelve null solo si alguno es inválido (el problema ya queda anotado). */
private fun ScheduleRequest.validateInput(validator: Validator): ScheduleInput? {
    val time = ScheduleRules.parseTime(timeOfDay.trim())
    val daysIssue = ScheduleRules.daysIssue(daysOfWeek)
    validator.field("timeOfDay", ScheduleRules.timeIssue(time))
    validator.field("daysOfWeek", daysIssue)
    return if (time != null && daysIssue == null) ScheduleInput(time, daysOfWeek.sorted()) else null
}
