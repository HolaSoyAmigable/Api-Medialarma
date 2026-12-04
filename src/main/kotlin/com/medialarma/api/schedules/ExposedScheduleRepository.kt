package com.medialarma.api.schedules

import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncColumns
import com.medialarma.api.common.SyncCursor
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.fetchSyncPage
import com.medialarma.api.common.isUniqueViolation
import com.medialarma.api.common.toUtcOffset
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.util.UUID

private val syncColumns = SyncColumns(
    userId = SchedulesTable.userId,
    id = SchedulesTable.id,
    updatedAt = SchedulesTable.updatedAt,
    deletedAt = SchedulesTable.deletedAt,
)

// Igual que en medicamentos: las columnas siempre se escriben como SchedulesTable.xxx para no confundirlas
// con los parámetros locales del mismo nombre.
class ExposedScheduleRepository(private val database: Database) : ScheduleRepository {

    override suspend fun findById(userId: UUID, id: UUID, includeDeleted: Boolean): Schedule? = database.dbQuery {
        SchedulesTable.selectAll()
            .where {
                val owned = (SchedulesTable.userId eq userId) and (SchedulesTable.id eq id)
                if (includeDeleted) owned else owned and SchedulesTable.deletedAt.isNull()
            }
            .singleOrNull()
            ?.toSchedule()
    }

    override suspend fun create(userId: UUID, schedule: Schedule): Boolean =
        try {
            database.dbQuery {
                SchedulesTable.insert {
                    it[SchedulesTable.id] = schedule.id
                    it[SchedulesTable.userId] = userId
                    it[SchedulesTable.medicationId] = schedule.medicationId
                    it[SchedulesTable.timeOfDay] = schedule.timeOfDay
                    it[SchedulesTable.daysOfWeek] = DaysOfWeek.toMask(schedule.daysOfWeek).toShort()
                    it[SchedulesTable.createdAt] = schedule.createdAt.toUtcOffset()
                    it[SchedulesTable.updatedAt] = schedule.updatedAt.toUtcOffset()
                    it[SchedulesTable.deletedAt] = schedule.deletedAt?.toUtcOffset()
                }
            }
            true
        } catch (e: Exception) {
            if (e.isUniqueViolation()) false else throw e
        }

    override suspend fun update(userId: UUID, id: UUID, input: ScheduleInput, updatedAt: Instant): Schedule? =
        database.dbQuery {
            val owned = (SchedulesTable.id eq id) and
                    (SchedulesTable.userId eq userId) and
                    SchedulesTable.deletedAt.isNull()
            val updated = SchedulesTable.update({ owned }) {
                it[SchedulesTable.timeOfDay] = input.timeOfDay
                it[SchedulesTable.daysOfWeek] = DaysOfWeek.toMask(input.daysOfWeek).toShort()
                it[SchedulesTable.updatedAt] = updatedAt.toUtcOffset()
            }
            if (updated == 0) {
                null
            } else {
                SchedulesTable.selectAll().where { SchedulesTable.id eq id }.single().toSchedule()
            }
        }

    override suspend fun softDelete(userId: UUID, id: UUID, at: Instant): Boolean = database.dbQuery {
        val now = at.toUtcOffset()
        val owned = (SchedulesTable.id eq id) and
                (SchedulesTable.userId eq userId) and
                SchedulesTable.deletedAt.isNull()
        SchedulesTable.update({ owned }) {
            it[SchedulesTable.deletedAt] = now
            it[SchedulesTable.updatedAt] = now
        } > 0
    }

    override suspend fun countActiveForMedication(userId: UUID, medicationId: UUID): Long = database.dbQuery {
        SchedulesTable.selectAll()
            .where {
                (SchedulesTable.userId eq userId) and
                        (SchedulesTable.medicationId eq medicationId) and
                        SchedulesTable.deletedAt.isNull()
            }
            .count()
    }

    override suspend fun listChanges(userId: UUID, query: SyncQuery, medicationId: UUID?): Page<Schedule> =
        database.dbQuery {
            SchedulesTable.fetchSyncPage<Schedule>(
                columns = syncColumns,
                userId = userId,
                query = query,
                extraFilter = medicationId?.let { SchedulesTable.medicationId eq it },
                mapRow = { it.toSchedule() },
                cursorOf = { SyncCursor(it.updatedAt, it.id) },
            )
        }
}

private fun ResultRow.toSchedule() = Schedule(
    id = this[SchedulesTable.id],
    medicationId = this[SchedulesTable.medicationId],
    timeOfDay = this[SchedulesTable.timeOfDay],
    daysOfWeek = DaysOfWeek.fromMask(this[SchedulesTable.daysOfWeek].toInt()),
    createdAt = this[SchedulesTable.createdAt].toInstant(),
    updatedAt = this[SchedulesTable.updatedAt].toInstant(),
    deletedAt = this[SchedulesTable.deletedAt]?.toInstant(),
)
