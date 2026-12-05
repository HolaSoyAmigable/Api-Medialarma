package com.medialarma.api.medications

import com.medialarma.api.common.AppException
import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.common.nowUtc
import java.time.Clock
import java.util.UUID

/** [created] es true si se creó (201) y false si el id ya existía y se devuelve lo guardado (200). */
data class CreateResult(val medication: Medication, val created: Boolean)

class MedicationService(
    private val medications: MedicationRepository,
    private val clock: Clock,
) {
    suspend fun list(userId: UUID, query: SyncQuery): Page<Medication> =
        medications.listChanges(userId, query)

    /** Un medicamento ajeno, inexistente o borrado da 404, sin distinguir entre los tres casos. */
    suspend fun get(userId: UUID, id: UUID): Medication =
        medications.findById(userId, id) ?: throw notFound()

    suspend fun create(userId: UUID, newMedication: NewMedication): CreateResult {
        // 1. Reintento de un POST ya procesado (aunque luego se haya borrado): se devuelve lo guardado.
        medications.findById(userId, newMedication.id, includeDeleted = true)
            ?.let { return CreateResult(it, created = false) }

        // 2. Cuota. Va después del paso 1 para que un reintento nunca falle por cuota. No es exacta bajo
        //    concurrencia (dos POST simultáneos podrían pasar los dos); basta como protección contra abuso.
        if (medications.countActive(userId) >= MAX_ACTIVE_PER_USER) {
            throw AppException.Conflict("QUOTA_EXCEEDED", "Se alcanzó el máximo de $MAX_ACTIVE_PER_USER medicamentos")
        }

        val now = clock.nowUtc()
        val input = newMedication.input
        val medication = Medication(
            id = newMedication.id,
            name = input.name,
            dosage = input.dosage,
            notes = input.notes,
            startDate = input.startDate,
            endDate = input.endDate,
            active = input.active,
            extras = input.extras,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        if (medications.create(userId, medication)) return CreateResult(medication, created = true)

        // 3. El insert falló porque el id ya existe. Si es del mismo usuario, otra petición idéntica se coló
        //    entre el paso 1 y este (carrera) y se devuelve lo guardado; si no, el id es de otro usuario.
        val existing = medications.findById(userId, newMedication.id, includeDeleted = true)
            ?: throw AppException.Conflict("ID_ALREADY_EXISTS", "El id ya pertenece a otro recurso")
        return CreateResult(existing, created = false)
    }

    suspend fun update(userId: UUID, id: UUID, input: MedicationInput): Medication =
        medications.update(userId, id, input, clock.nowUtc()) ?: throw notFound()

    /** Idempotente: borrar algo que ya estaba borrado termina bien. Un medicamento ajeno o inexistente da 404. */
    suspend fun delete(userId: UUID, id: UUID) {
        if (medications.softDelete(userId, id, clock.nowUtc())) return
        // No lo borró esta llamada: o ya estaba borrado por su dueño (204) o no existe / es ajeno (404).
        medications.findById(userId, id, includeDeleted = true) ?: throw notFound()
    }

    private fun notFound() = AppException.NotFound("Medicamento")

    companion object {
        const val MAX_ACTIVE_PER_USER = 200
    }
}