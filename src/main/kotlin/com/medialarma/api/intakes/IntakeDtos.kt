package com.medialarma.api.intakes

import com.medialarma.api.common.INSTANT_FORMAT_ISSUE
import com.medialarma.api.common.Validator
import com.medialarma.api.common.toInstantOrNull
import com.medialarma.api.common.toUuidOrNull
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Cuerpo de POST y PUT /intakes. En POST son obligatorios id, medicationId, scheduledAt y status; scheduleId
 * y takenAt son opcionales (takenAt es obligatorio si status es TAKEN y debe ser null en los demás casos).
 * En PUT todo lo que no sea status/takenAt es opcional y, si viene, debe coincidir con lo guardado.
 * Los valores por defecto hacen que un campo ausente dé VALIDATION_ERROR con el campo señalado.
 */
@Serializable
data class IntakeRequest(
    val id: String? = null,
    val medicationId: String? = null,
    val scheduleId: String? = null,
    val scheduledAt: String? = null,
    val status: String = "",
    val takenAt: String? = null,
)

// Sin valores por defecto: así los nulos (scheduleId, takenAt, deletedAt) sí aparecen en el JSON.
@Serializable
data class IntakeResponse(
    val id: String,
    val medicationId: String,
    val scheduleId: String?,
    val scheduledAt: String,
    val status: String,
    val takenAt: String?,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
)

fun Intake.toResponse() = IntakeResponse(
    id = id.toString(),
    medicationId = medicationId.toString(),
    scheduleId = scheduleId?.toString(),
    scheduledAt = scheduledAt.toString(),
    status = status.name,
    takenAt = takenAt?.toString(),
    createdAt = createdAt.toString(),
    updatedAt = updatedAt.toString(),
    deletedAt = deletedAt?.toString(),
)

fun IntakeRequest.validateForCreate(): NewIntake {
    val validator = Validator()
    val intakeId = id?.toUuidOrNull()
    val medicationUuid = medicationId?.toUuidOrNull()
    val scheduleUuid = scheduleId?.toUuidOrNull()
    val scheduled = scheduledAt?.toInstantOrNull()
    validator.field("id", requiredUuidIssue(id, intakeId))
    validator.field("medicationId", requiredUuidIssue(medicationId, medicationUuid))
    validator.field("scheduleId", optionalUuidIssue(scheduleId, scheduleUuid))
    validator.field(
        "scheduledAt",
        when {
            scheduledAt.isNullOrBlank() -> "Es obligatorio"
            scheduled == null -> INSTANT_FORMAT_ISSUE
            else -> null
        },
    )
    val input = validateInput(validator)
    validator.throwIfInvalid()
    // Si llegamos aquí no hubo problemas, así que todo lo anterior es válido.
    return NewIntake(
        id = requireNotNull(intakeId),
        medicationId = requireNotNull(medicationUuid),
        scheduleId = scheduleUuid,
        scheduledAt = requireNotNull(scheduled),
        input = requireNotNull(input),
    )
}

fun IntakeRequest.validateForUpdate(pathId: UUID): IntakeUpdate {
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
    val scheduleUuid = scheduleId?.toUuidOrNull()
    val scheduled = scheduledAt?.toInstantOrNull()
    validator.field("medicationId", optionalUuidIssue(medicationId, medicationUuid))
    validator.field("scheduleId", optionalUuidIssue(scheduleId, scheduleUuid))
    validator.field("scheduledAt", if (scheduledAt != null && scheduled == null) INSTANT_FORMAT_ISSUE else null)
    val input = validateInput(validator)
    validator.throwIfInvalid()
    return IntakeUpdate(requireNotNull(input), medicationUuid, scheduleUuid, scheduled)
}

private fun requiredUuidIssue(raw: String?, parsed: UUID?): String? = when {
    raw.isNullOrBlank() -> "Es obligatorio"
    parsed == null -> "Debe ser un UUID válido"
    else -> null
}

private fun optionalUuidIssue(raw: String?, parsed: UUID?): String? =
    if (raw != null && parsed == null) "Debe ser un UUID válido" else null

/** Valida status y takenAt juntos. Devuelve null solo si alguno es inválido (el problema ya queda anotado). */
private fun IntakeRequest.validateInput(validator: Validator): IntakeInput? {
    val parsedStatus = IntakeStatus.fromText(status)
    val taken = takenAt?.toInstantOrNull()
    val takenIssue = IntakeRules.takenAtIssue(parsedStatus, takenAt, taken)
    validator.field("status", if (parsedStatus == null) IntakeRules.STATUS_ISSUE else null)
    validator.field("takenAt", takenIssue)
    return if (parsedStatus != null && takenIssue == null) IntakeInput(parsedStatus, taken) else null
}
