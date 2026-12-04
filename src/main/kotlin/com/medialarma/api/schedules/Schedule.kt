package com.medialarma.api.schedules

import java.time.Instant
import java.time.LocalTime
import java.util.UUID

/**
 * Horario de toma tal como lo devuelve un repositorio. El dueño (user_id) nunca viaja en el modelo.
 * [daysOfWeek] usa la numeración ISO (1 = lunes ... 7 = domingo), sin repetidos y en orden ascendente.
 */
data class Schedule(
    val id: UUID,
    val medicationId: UUID,
    val timeOfDay: LocalTime,
    val daysOfWeek: List<Int>,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant?,
)

/** Campos que el cliente puede modificar, ya validados y normalizados. */
data class ScheduleInput(
    val timeOfDay: LocalTime,
    val daysOfWeek: List<Int>,
)

/** Datos de un POST: el id y el medicamento los define la app. */
data class NewSchedule(
    val id: UUID,
    val medicationId: UUID,
    val input: ScheduleInput,
)

/**
 * Datos de un PUT. [medicationId] es opcional en el cuerpo; si viene, debe coincidir con el del horario
 * guardado (un horario no puede cambiar de medicamento).
 */
data class ScheduleUpdate(
    val input: ScheduleInput,
    val medicationId: UUID?,
)
