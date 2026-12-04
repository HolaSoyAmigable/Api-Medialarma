package com.medialarma.api.schedules

import com.medialarma.api.common.AppException
import com.medialarma.api.common.FieldIssue
import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.common.nowUtc
import com.medialarma.api.medications.MedicationRepository
import java.time.Clock
import java.util.UUID

/** [created] es true si se creó (201) y false si el id ya existía y se devuelve lo guardado (200). */
data class CreateScheduleResult(val schedule: Schedule, val created: Boolean)

class ScheduleService(
    private val schedules: ScheduleRepository,
    private val medications: MedicationRepository,
    private val clock: Clock,
) {
    suspend fun list(userId: UUID, query: SyncQuery, medicationId: UUID?): Page<Schedule> =
        schedules.listChanges(userId, query, medicationId)

    /** Un horario ajeno, inexistente o borrado da 404, sin distinguir entre los tres casos. */
    suspend fun get(userId: UUID, id: UUID): Schedule =
        schedules.findById(userId, id) ?: throw notFound()

    suspend fun create(userId: UUID, newSchedule: NewSchedule): CreateScheduleResult {
        // 1. Reintento de un POST ya procesado (aunque luego se haya borrado): se devuelve lo guardado.
        //    Va primero para que un reintento nunca falle por referencia ni por cuota.
        schedules.findById(userId, newSchedule.id, includeDeleted = true)
            ?.let { return CreateScheduleResult(it, created = false) }

        // 2. El medicamento debe ser del usuario y no estar borrado.
        if (medications.findById(userId, newSchedule.medicationId) == null) {
            throw AppException.BadRequest("INVALID_REFERENCE", "El medicamento no existe")
        }

        // 3. Cuota por medicamento. No es exacta bajo concurrencia; basta como protección contra abuso.
        if (schedules.countActiveForMedication(userId, newSchedule.medicationId) >= ScheduleRules.MAX_PER_MEDICATION) {
            throw AppException.Conflict(
                "QUOTA_EXCEEDED",
                "Se alcanzó el máximo de ${ScheduleRules.MAX_PER_MEDICATION} horarios por medicamento",
            )
        }

        val now = clock.nowUtc()
        val schedule = Schedule(
            id = newSchedule.id,
            medicationId = newSchedule.medicationId,
            timeOfDay = newSchedule.input.timeOfDay,
            daysOfWeek = newSchedule.input.daysOfWeek,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        if (schedules.create(userId, schedule)) return CreateScheduleResult(schedule, created = true)

        // 4. El insert falló porque el id ya existe: si es del mismo usuario, otra petición idéntica se coló
        //    entre el paso 1 y este (carrera) y se devuelve lo guardado; si no, el id es de otro usuario.
        val existing = schedules.findById(userId, newSchedule.id, includeDeleted = true)
            ?: throw AppException.Conflict("ID_ALREADY_EXISTS", "El id ya pertenece a otro recurso")
        return CreateScheduleResult(existing, created = false)
    }

    suspend fun update(userId: UUID, id: UUID, update: ScheduleUpdate): Schedule {
        val current = schedules.findById(userId, id) ?: throw notFound()
        if (update.medicationId != null && update.medicationId != current.medicationId) {
            throw AppException.Validation(
                listOf(FieldIssue("medicationId", "No se puede cambiar el medicamento de un horario")),
            )
        }
        return schedules.update(userId, id, update.input, clock.nowUtc()) ?: throw notFound()
    }

    /** Idempotente: borrar algo que ya estaba borrado termina bien. Un horario ajeno o inexistente da 404. */
    suspend fun delete(userId: UUID, id: UUID) {
        if (schedules.softDelete(userId, id, clock.nowUtc())) return
        // No lo borró esta llamada: o ya estaba borrado por su dueño (204) o no existe / es ajeno (404).
        schedules.findById(userId, id, includeDeleted = true) ?: throw notFound()
    }

    private fun notFound() = AppException.NotFound("Horario")
}
