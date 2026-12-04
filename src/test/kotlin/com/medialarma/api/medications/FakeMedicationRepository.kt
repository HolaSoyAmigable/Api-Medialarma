package com.medialarma.api.medications

import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncQuery
import java.time.Instant
import java.util.UUID

class FakeMedicationRepository : MedicationRepository {
    private data class Row(val userId: UUID, val medication: Medication)

    private val rows = mutableMapOf<UUID, Row>()

    /** Simula una petición concurrente: la siguiente búsqueda por id no ve el registro aunque exista. */
    var hideNextLookup = false

    override suspend fun findById(userId: UUID, id: UUID, includeDeleted: Boolean): Medication? {
        if (hideNextLookup) {
            hideNextLookup = false
            return null
        }
        val row = rows[id] ?: return null
        if (row.userId != userId) return null
        if (row.medication.deletedAt != null && !includeDeleted) return null
        return row.medication
    }

    override suspend fun create(userId: UUID, medication: Medication): Boolean {
        if (rows.containsKey(medication.id)) return false
        rows[medication.id] = Row(userId, medication)
        return true
    }

    override suspend fun update(userId: UUID, id: UUID, input: MedicationInput, updatedAt: Instant): Medication? {
        val row = rows[id] ?: return null
        if (row.userId != userId || row.medication.deletedAt != null) return null
        val updated = row.medication.copy(
            name = input.name,
            dosage = input.dosage,
            notes = input.notes,
            startDate = input.startDate,
            endDate = input.endDate,
            active = input.active,
            updatedAt = updatedAt,
        )
        rows[id] = row.copy(medication = updated)
        return updated
    }

    override suspend fun softDelete(userId: UUID, id: UUID, at: Instant): Boolean {
        val row = rows[id] ?: return false
        if (row.userId != userId || row.medication.deletedAt != null) return false
        rows[id] = row.copy(medication = row.medication.copy(deletedAt = at, updatedAt = at))
        return true
    }

    override suspend fun countActive(userId: UUID): Long =
        rows.values.count { it.userId == userId && it.medication.deletedAt == null }.toLong()

    /** No emula la paginación (eso lo prueba el repositorio real): devuelve todo lo filtrado en una sola página. */
    override suspend fun listChanges(userId: UUID, query: SyncQuery): Page<Medication> {
        val items = rows.values
            .filter { it.userId == userId }
            .map { it.medication }
            .filter { query.includeDeleted || it.deletedAt == null }
            .filter { query.updatedSince == null || it.updatedAt >= query.updatedSince }
            .sortedWith(compareBy({ it.updatedAt }, { it.id.toString() }))
        return Page(items, null)
    }
}