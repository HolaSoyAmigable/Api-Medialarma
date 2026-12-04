package com.medialarma.api.medications

import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Medicamento tal como lo devuelve un repositorio. El dueño (user_id) nunca viaja en el modelo. */
data class Medication(
    val id: UUID,
    val name: String,
    val dosage: String,
    val notes: String?,
    val startDate: LocalDate,
    val endDate: LocalDate?,
    val active: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant?,
)

/** Campos que el cliente puede escribir, ya validados y normalizados. */
data class MedicationInput(
    val name: String,
    val dosage: String,
    val notes: String?,
    val startDate: LocalDate,
    val endDate: LocalDate?,
    val active: Boolean,
)

/** Datos de un POST: el id lo genera la app. */
data class NewMedication(val id: UUID, val input: MedicationInput)