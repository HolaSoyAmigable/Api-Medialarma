package com.medialarma.api.schedules

import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncQuery
import java.time.Instant
import java.util.UUID

class FakeScheduleRepository : ScheduleRepository {
    private data class Row(val userId: UUID, val schedule: Schedule)

    private val rows = mutableMapOf<UUID, Row>()

    /** Simula una petición concurrente: la siguiente búsqueda por id no ve el registro aunque exista. */
    var hideNextLookup = false

    override suspend fun findById(userId: UUID, id: UUID, includeDeleted: Boolean): Schedule? {
        if (hideNextLookup) {
            hideNextLookup = false
            return null
        }
        val row = rows[id] ?: return null
        if (row.userId != userId) return null
        if (row.schedule.deletedAt != null && !includeDeleted) return null
        return row.schedule
    }

    override suspend fun create(userId: UUID, schedule: Schedule): Boolean {
        if (rows.containsKey(schedule.id)) return false
        rows[schedule.id] = Row(userId, schedule)
        return true
    }

    override suspend fun update(userId: UUID, id: UUID, input: ScheduleInput, updatedAt: Instant): Schedule? {
        val row = rows[id] ?: return null
        if (row.userId != userId || row.schedule.deletedAt != null) return null
        val updated = row.schedule.copy(
            timeOfDay = input.timeOfDay,
            daysOfWeek = input.daysOfWeek,
            updatedAt = updatedAt,
        )
        rows[id] = row.copy(schedule = updated)
        return updated
    }

    override suspend fun softDelete(userId: UUID, id: UUID, at: Instant): Boolean {
        val row = rows[id] ?: return false
        if (row.userId != userId || row.schedule.deletedAt != null) return false
        rows[id] = row.copy(schedule = row.schedule.copy(deletedAt = at, updatedAt = at))
        return true
    }

    override suspend fun countActiveForMedication(userId: UUID, medicationId: UUID): Long =
        rows.values.count {
            it.userId == userId && it.schedule.medicationId == medicationId && it.schedule.deletedAt == null
        }.toLong()

    /** No emula la paginación (eso lo prueba el repositorio real): devuelve todo lo filtrado en una sola página. */
    override suspend fun listChanges(userId: UUID, query: SyncQuery, medicationId: UUID?): Page<Schedule> {
        val items = rows.values
            .filter { it.userId == userId }
            .map { it.schedule }
            .filter { medicationId == null || it.medicationId == medicationId }
            .filter { query.includeDeleted || it.deletedAt == null }
            .filter { query.updatedSince == null || it.updatedAt >= query.updatedSince }
            .sortedWith(compareBy({ it.updatedAt }, { it.id.toString() }))
        return Page(items, null)
    }
}
