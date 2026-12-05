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
    /** Cuándo se subió la foto actual; null si no tiene. */
    val photoUpdatedAt: Instant? = null,
    val extras: MedicationExtras = MedicationExtras(),
)

/**
 * Datos agregados en la V3: inventario, "según necesidad" e instrucciones. Van agrupados y con valores por
 * defecto para que el código y las pruebas anteriores sigan funcionando sin cambios.
 */
data class MedicationExtras(
    /** Pastillas que quedan; null = no se lleva la cuenta. */
    val stock: Int? = null,
    /** Avisar al llegar a esta cantidad; null = la app usa su valor por defecto. */
    val refillThreshold: Int? = null,
    /** Sin horarios ni alarmas: se registra cada toma a mano. */
    val asNeeded: Boolean = false,
    /** Máximo de tomas al día (solo "según necesidad"); null = sin límite. */
    val maxDailyDoses: Int? = null,
    /** Códigos de [MedicationRules.INSTRUCTIONS], sin repetir y en el orden de esa lista. */
    val instructions: List<String> = emptyList(),
)

/** Campos que el cliente puede escribir, ya validados y normalizados. */
data class MedicationInput(
    val name: String,
    val dosage: String,
    val notes: String?,
    val startDate: LocalDate,
    val endDate: LocalDate?,
    val active: Boolean,
    val extras: MedicationExtras = MedicationExtras(),
)

/** Datos de un POST: el id lo genera la app. */
data class NewMedication(val id: UUID, val input: MedicationInput)