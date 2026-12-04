package com.medialarma.api.intakes

import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncQuery
import java.time.Instant
import java.util.UUID

class FakeIntakeRepository : IntakeRepository {
    private data class Row(val userId: UUID, val intake: Intake)

    private val rows = mutableMapOf<UUID, Row>()

    /** Simula una petición concurrente: la siguiente búsqueda por id no ve el registro aunque exista. */
    var hideNextLookup = false

    override suspend fun findById(userId: UUID, id: UUID, includeDeleted: Boolean): Intake? {
        if (hideNextLookup) {
            hideNextLookup = false
            return null
        }
        val row = rows[id] ?: return null
        if (row.userId != userId) return null
        if (row.intake.deletedAt != null && !includeDeleted) return null
        return row.intake
    }

    override suspend fun findActiveBySlot(userId: UUID, medicationId: UUID, scheduledAt: Instant): Intake? =
        rows.values
            .map { it.intake to it.userId }
            .firstOrNull { (intake, owner) ->
                owner == userId && intake.medicationId == medicationId &&
                        intake.scheduledAt == scheduledAt && intake.deletedAt == null
            }
            ?.first

    /** Igual que la base: falla si el id existe (de cualquier usuario) o si la ranura está ocupada. */
    override suspend fun create(userId: UUID, intake: Intake): Boolean {
        if (rows.containsKey(intake.id)) return false
        if (intake.deletedAt == null && findActiveBySlot(userId, intake.medicationId, intake.scheduledAt) != null) {
            return false
        }
        rows[intake.id] = Row(userId, intake)
        return true
    }

    override suspend fun update(userId: UUID, id: UUID, input: IntakeInput, updatedAt: Instant): Intake? {
        val row = rows[id] ?: return null
        if (row.userId != userId || row.intake.deletedAt != null) return null
        val updated = row.intake.copy(status = input.status, takenAt = input.takenAt, updatedAt = updatedAt)
        rows[id] = row.copy(intake = updated)
        return updated
    }

    override suspend fun softDelete(userId: UUID, id: UUID, at: Instant): Boolean {
        val row = rows[id] ?: return false
        if (row.userId != userId || row.intake.deletedAt != null) return false
        rows[id] = row.copy(intake = row.intake.copy(deletedAt = at, updatedAt = at))
        return true
    }

    /** No emula la paginación (eso lo prueba el repositorio real): devuelve todo lo filtrado en una sola página. */
    override suspend fun listChanges(userId: UUID, query: SyncQuery, filter: IntakeFilter): Page<Intake> {
        val items = rows.values
            .filter { it.userId == userId }
            .map { it.intake }
            .filter { filter.medicationId == null || it.medicationId == filter.medicationId }
            .filter { filter.status == null || it.status == filter.status }
            .filter { filter.from == null || it.scheduledAt >= filter.from }
            .filter { filter.to == null || it.scheduledAt < filter.to }
            .filter { query.includeDeleted || it.deletedAt == null }
            .filter { query.updatedSince == null || it.updatedAt >= query.updatedSince }
            .sortedWith(compareBy({ it.updatedAt }, { it.id.toString() }))
        return Page(items, null)
    }
}
