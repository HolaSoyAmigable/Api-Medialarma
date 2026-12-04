package com.medialarma.api.intakes

import com.medialarma.api.common.AppException
import com.medialarma.api.common.FieldIssue
import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.common.nowUtc
import com.medialarma.api.medications.MedicationRepository
import com.medialarma.api.schedules.ScheduleRepository
import java.time.Clock
import java.util.UUID

/** [created] es true si se creó (201) y false si el id ya existía y se devuelve lo guardado (200). */
data class CreateIntakeResult(val intake: Intake, val created: Boolean)

class IntakeService(
    private val intakes: IntakeRepository,
    private val medications: MedicationRepository,
    private val schedules: ScheduleRepository,
    private val clock: Clock,
    private val alerts: DoseAlerts = DoseAlerts.None,
) {
    suspend fun list(userId: UUID, query: SyncQuery, filter: IntakeFilter): Page<Intake> =
        intakes.listChanges(userId, query, filter)

    /** Una toma ajena, inexistente o borrada da 404, sin distinguir entre los tres casos. */
    suspend fun get(userId: UUID, id: UUID): Intake =
        intakes.findById(userId, id) ?: throw notFound()

    suspend fun create(userId: UUID, newIntake: NewIntake): CreateIntakeResult {
        // 1. Reintento de un POST ya procesado (aunque luego se haya borrado): se devuelve lo guardado.
        //    Va primero para que un reintento nunca falle por referencia ni por duplicado.
        intakes.findById(userId, newIntake.id, includeDeleted = true)
            ?.let { return CreateIntakeResult(it, created = false) }

        // 2. El medicamento debe ser del usuario y no estar borrado.
        if (medications.findById(userId, newIntake.medicationId) == null) {
            throw AppException.BadRequest("INVALID_REFERENCE", "El medicamento no existe")
        }

        // 3. Si trae horario, debe ser del usuario y de ese mismo medicamento. Se acepta uno borrado: el
        //    historial de tomas no debe perderse porque el horario se haya quitado después.
        newIntake.scheduleId?.let { checkSchedule(userId, it, newIntake.medicationId) }

        // 4. La ranura (medicamento + hora programada) no puede estar ocupada por otra toma no borrada.
        //    Si la ocupa esta misma toma (otra petición idéntica se coló entre el paso 1 y este), es un reintento.
        intakes.findActiveBySlot(userId, newIntake.medicationId, newIntake.scheduledAt)?.let { holder ->
            if (holder.id == newIntake.id) return CreateIntakeResult(holder, created = false)
            throw duplicate()
        }

        val now = clock.nowUtc()
        val intake = Intake(
            id = newIntake.id,
            medicationId = newIntake.medicationId,
            scheduleId = newIntake.scheduleId,
            scheduledAt = newIntake.scheduledAt,
            status = newIntake.input.status,
            takenAt = newIntake.input.takenAt,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        if (intakes.create(userId, intake)) {
            alerts.onIntakeSaved(userId, intake, previousStatus = null)
            return CreateIntakeResult(intake, created = true)
        }

        // 5. El insert falló por unicidad. Puede ser una petición idéntica que ganó la carrera (se devuelve lo
        //    guardado), otra toma que ocupó la ranura, o un id que pertenece a otro usuario.
        intakes.findById(userId, newIntake.id, includeDeleted = true)
            ?.let { return CreateIntakeResult(it, created = false) }
        if (intakes.findActiveBySlot(userId, newIntake.medicationId, newIntake.scheduledAt) != null) throw duplicate()
        throw AppException.Conflict("ID_ALREADY_EXISTS", "El id ya pertenece a otro recurso")
    }

    suspend fun update(userId: UUID, id: UUID, update: IntakeUpdate): Intake {
        val current = intakes.findById(userId, id) ?: throw notFound()
        val immutableIssues = buildList {
            if (update.medicationId != null && update.medicationId != current.medicationId) {
                add(FieldIssue("medicationId", "No se puede cambiar el medicamento de una toma"))
            }
            if (update.scheduleId != null && update.scheduleId != current.scheduleId) {
                add(FieldIssue("scheduleId", "No se puede cambiar el horario de una toma"))
            }
            if (update.scheduledAt != null && update.scheduledAt != current.scheduledAt) {
                add(FieldIssue("scheduledAt", "No se puede cambiar la hora programada de una toma"))
            }
        }
        if (immutableIssues.isNotEmpty()) throw AppException.Validation(immutableIssues)
        val updated = intakes.update(userId, id, update.input, clock.nowUtc()) ?: throw notFound()
        if (updated.status != current.status) alerts.onIntakeSaved(userId, updated, previousStatus = current.status)
        return updated
    }

    /** Idempotente: borrar algo que ya estaba borrado termina bien. Una toma ajena o inexistente da 404. */
    suspend fun delete(userId: UUID, id: UUID) {
        if (intakes.softDelete(userId, id, clock.nowUtc())) return
        // No la borró esta llamada: o ya estaba borrada por su dueño (204) o no existe / es ajena (404).
        intakes.findById(userId, id, includeDeleted = true) ?: throw notFound()
    }

    private suspend fun checkSchedule(userId: UUID, scheduleId: UUID, medicationId: UUID) {
        val schedule = schedules.findById(userId, scheduleId, includeDeleted = true)
            ?: throw AppException.BadRequest("INVALID_REFERENCE", "El horario no existe")
        if (schedule.medicationId != medicationId) {
            throw AppException.BadRequest("INVALID_REFERENCE", "El horario no pertenece a ese medicamento")
        }
    }

    private fun notFound() = AppException.NotFound("Toma")

    private fun duplicate() = AppException.Conflict(
        "DUPLICATE_INTAKE",
        "Ya existe una toma registrada para ese medicamento y esa hora",
    )
}
