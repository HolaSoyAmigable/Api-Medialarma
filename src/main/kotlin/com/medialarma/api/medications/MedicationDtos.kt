package com.medialarma.api.medications

import com.medialarma.api.common.Validator
import com.medialarma.api.common.toUuidOrNull
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Cuerpo de POST y PUT /medications. El id es obligatorio en POST; en PUT es opcional y, si viene,
 * debe coincidir con el de la ruta. Los valores por defecto hacen que un campo ausente dé
 * VALIDATION_ERROR (con el campo señalado) en vez de MALFORMED_REQUEST.
 */
@Serializable
data class MedicationRequest(
    val id: String? = null,
    val name: String = "",
    val dosage: String = "",
    val notes: String? = null,
    val startDate: String = "",
    val endDate: String? = null,
    val active: Boolean = true,
    // V3: opcionales; si no vienen, el medicamento queda sin inventario, con horario y sin instrucciones.
    val stock: Int? = null,
    val refillThreshold: Int? = null,
    val asNeeded: Boolean = false,
    val maxDailyDoses: Int? = null,
    val instructions: List<String> = emptyList(),
)

// Sin valores por defecto: así los nulos (notes, endDate, deletedAt) sí aparecen en el JSON, como pide el contrato.
@Serializable
data class MedicationResponse(
    val id: String,
    val name: String,
    val dosage: String,
    val notes: String?,
    val startDate: String,
    val endDate: String?,
    val active: Boolean,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
    /** Cuándo se subió la foto actual; null si no tiene (GET /medications/{id}/photo da 404). */
    val photoUpdatedAt: String?,
    val stock: Int?,
    val refillThreshold: Int?,
    val asNeeded: Boolean,
    val maxDailyDoses: Int?,
    val instructions: List<String>,
)

fun Medication.toResponse() = MedicationResponse(
    id = id.toString(),
    name = name,
    dosage = dosage,
    notes = notes,
    startDate = startDate.toString(),
    endDate = endDate?.toString(),
    active = active,
    createdAt = createdAt.toString(),
    updatedAt = updatedAt.toString(),
    deletedAt = deletedAt?.toString(),
    photoUpdatedAt = photoUpdatedAt?.toString(),
    stock = extras.stock,
    refillThreshold = extras.refillThreshold,
    asNeeded = extras.asNeeded,
    maxDailyDoses = extras.maxDailyDoses,
    instructions = extras.instructions,
)

fun MedicationRequest.validateForCreate(): NewMedication {
    val validator = Validator()
    val medicationId = id?.toUuidOrNull()
    validator.field(
        "id",
        when {
            id.isNullOrBlank() -> "Es obligatorio"
            medicationId == null -> "Debe ser un UUID válido"
            else -> null
        },
    )
    val input = validateInput(validator)
    validator.throwIfInvalid()
    // Si llegamos aquí no hubo problemas, así que id y fecha de inicio son válidos.
    return NewMedication(requireNotNull(medicationId), requireNotNull(input))
}

fun MedicationRequest.validateForUpdate(pathId: UUID): MedicationInput {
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
    val input = validateInput(validator)
    validator.throwIfInvalid()
    return requireNotNull(input)
}

/** Valida y normaliza los campos comunes. Devuelve null solo si la fecha de inicio no es válida (ya queda anotada). */
private fun MedicationRequest.validateInput(validator: Validator): MedicationInput? {
    val cleanName = name.trim()
    val cleanDosage = dosage.trim()
    val cleanNotes = notes?.trim()?.ifEmpty { null }
    val start = MedicationRules.parseDate(startDate)
    val end = endDate?.let { MedicationRules.parseDate(it) }

    validator.field("name", MedicationRules.nameIssue(cleanName))
    validator.field("dosage", MedicationRules.dosageIssue(cleanDosage))
    validator.field("notes", MedicationRules.notesIssue(cleanNotes))
    validator.field("startDate", MedicationRules.startDateIssue(start))
    validator.field("endDate", MedicationRules.endDateIssue(endDate, start, end))
    validator.field("stock", MedicationRules.stockIssue(stock))
    validator.field("refillThreshold", MedicationRules.refillThresholdIssue(refillThreshold))
    validator.field("maxDailyDoses", MedicationRules.maxDailyDosesIssue(maxDailyDoses))
    validator.field("instructions", MedicationRules.instructionsIssue(instructions))

    val extras = MedicationExtras(
        stock = stock,
        refillThreshold = refillThreshold,
        asNeeded = asNeeded,
        // El límite diario solo tiene sentido "según necesidad".
        maxDailyDoses = if (asNeeded) maxDailyDoses else null,
        instructions = MedicationRules.INSTRUCTIONS.filter { it in instructions },
    )
    return if (start == null) null else MedicationInput(cleanName, cleanDosage, cleanNotes, start, end, active, extras)
}