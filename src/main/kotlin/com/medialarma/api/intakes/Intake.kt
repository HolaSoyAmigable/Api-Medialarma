package com.medialarma.api.intakes

import java.time.Instant
import java.util.UUID

/** TAKEN = tomada, SKIPPED = el usuario decidió omitirla, MISSED = pasó el tiempo sin registrarla. */
enum class IntakeStatus {
    TAKEN,
    SKIPPED,
    MISSED;

    companion object {
        /** Distingue mayúsculas: "taken" no es válido. */
        fun fromText(raw: String): IntakeStatus? = entries.firstOrNull { it.name == raw }
    }
}

/** Toma tal como la devuelve un repositorio. El dueño (user_id) nunca viaja en el modelo. */
data class Intake(
    val id: UUID,
    val medicationId: UUID,
    val scheduleId: UUID?,
    val scheduledAt: Instant,
    val status: IntakeStatus,
    val takenAt: Instant?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant?,
)

/** Lo que se puede modificar de una toma. Invariante: takenAt no es null si y solo si status == TAKEN. */
data class IntakeInput(
    val status: IntakeStatus,
    val takenAt: Instant?,
)

/** Datos de un POST: id, medicamento, horario y ranura (scheduledAt) los define la app. */
data class NewIntake(
    val id: UUID,
    val medicationId: UUID,
    val scheduleId: UUID?,
    val scheduledAt: Instant,
    val input: IntakeInput,
)

/**
 * Datos de un PUT. Los campos opcionales se compararán con lo guardado: una toma no cambia de
 * medicamento, de horario ni de ranura, así que si vienen deben coincidir.
 */
data class IntakeUpdate(
    val input: IntakeInput,
    val medicationId: UUID?,
    val scheduleId: UUID?,
    val scheduledAt: Instant?,
)

/** Filtros del listado. [from] es inclusivo y [to] exclusivo, y ambos actúan sobre scheduledAt. */
data class IntakeFilter(
    val medicationId: UUID? = null,
    val status: IntakeStatus? = null,
    val from: Instant? = null,
    val to: Instant? = null,
)
