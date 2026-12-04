package com.medialarma.api.intakes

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
    userId = IntakesTable.userId,
    id = IntakesTable.id,
    updatedAt = IntakesTable.updatedAt,
    deletedAt = IntakesTable.deletedAt,
)

// Igual que en los demás repositorios: las columnas siempre se escriben como IntakesTable.xxx para no
// confundirlas con los parámetros locales del mismo nombre.
class ExposedIntakeRepository(private val database: Database) : IntakeRepository {

    override suspend fun findById(userId: UUID, id: UUID, includeDeleted: Boolean): Intake? = database.dbQuery {
        IntakesTable.selectAll()
            .where {
                val owned = (IntakesTable.userId eq userId) and (IntakesTable.id eq id)
                if (includeDeleted) owned else owned and IntakesTable.deletedAt.isNull()
            }
            .singleOrNull()
            ?.toIntake()
    }

    override suspend fun findActiveBySlot(userId: UUID, medicationId: UUID, scheduledAt: Instant): Intake? =
        database.dbQuery {
            IntakesTable.selectAll()
                .where {
                    (IntakesTable.userId eq userId) and
                            (IntakesTable.medicationId eq medicationId) and
                            (IntakesTable.scheduledAt eq scheduledAt.toUtcOffset()) and
                            IntakesTable.deletedAt.isNull()
                }
                .singleOrNull()
                ?.toIntake()
        }

    override suspend fun create(userId: UUID, intake: Intake): Boolean =
        try {
            database.dbQuery {
                IntakesTable.insert {
                    it[IntakesTable.id] = intake.id
                    it[IntakesTable.userId] = userId
                    it[IntakesTable.medicationId] = intake.medicationId
                    it[IntakesTable.scheduleId] = intake.scheduleId
                    it[IntakesTable.scheduledAt] = intake.scheduledAt.toUtcOffset()
                    it[IntakesTable.status] = intake.status.name
                    it[IntakesTable.takenAt] = intake.takenAt?.toUtcOffset()
                    it[IntakesTable.createdAt] = intake.createdAt.toUtcOffset()
                    it[IntakesTable.updatedAt] = intake.updatedAt.toUtcOffset()
                    it[IntakesTable.deletedAt] = intake.deletedAt?.toUtcOffset()
                }
            }
            true
        } catch (e: Exception) {
            // Cubre las dos unicidades: la llave primaria (id repetido) y ux_intake_slot (ranura ocupada).
            if (e.isUniqueViolation()) false else throw e
        }

    override suspend fun update(userId: UUID, id: UUID, input: IntakeInput, updatedAt: Instant): Intake? =
        database.dbQuery {
            val owned = (IntakesTable.id eq id) and
                    (IntakesTable.userId eq userId) and
                    IntakesTable.deletedAt.isNull()
            val updated = IntakesTable.update({ owned }) {
                it[IntakesTable.status] = input.status.name
                it[IntakesTable.takenAt] = input.takenAt?.toUtcOffset()
                it[IntakesTable.updatedAt] = updatedAt.toUtcOffset()
            }
            if (updated == 0) {
                null
            } else {
                IntakesTable.selectAll().where { IntakesTable.id eq id }.single().toIntake()
            }
        }

    override suspend fun softDelete(userId: UUID, id: UUID, at: Instant): Boolean = database.dbQuery {
        val now = at.toUtcOffset()
        val owned = (IntakesTable.id eq id) and
                (IntakesTable.userId eq userId) and
                IntakesTable.deletedAt.isNull()
        IntakesTable.update({ owned }) {
            it[IntakesTable.deletedAt] = now
            it[IntakesTable.updatedAt] = now
        } > 0
    }

    override suspend fun listChanges(userId: UUID, query: SyncQuery, filter: IntakeFilter): Page<Intake> =
        database.dbQuery {
            val conditions = listOfNotNull<Op<Boolean>>(
                filter.medicationId?.let { IntakesTable.medicationId eq it },
                filter.status?.let { IntakesTable.status eq it.name },
                filter.from?.let { IntakesTable.scheduledAt greaterEq it.toUtcOffset() },
                filter.to?.let { IntakesTable.scheduledAt less it.toUtcOffset() },
            )
            IntakesTable.fetchSyncPage<Intake>(
                columns = syncColumns,
                userId = userId,
                query = query,
                extraFilter = conditions.reduceOrNull { left, right -> left and right },
                mapRow = { it.toIntake() },
                cursorOf = { SyncCursor(it.updatedAt, it.id) },
            )
        }
}

private fun ResultRow.toIntake() = Intake(
    id = this[IntakesTable.id],
    medicationId = this[IntakesTable.medicationId],
    scheduleId = this[IntakesTable.scheduleId],
    scheduledAt = this[IntakesTable.scheduledAt].toInstant(),
    status = IntakeStatus.valueOf(this[IntakesTable.status]),
    takenAt = this[IntakesTable.takenAt]?.toInstant(),
    createdAt = this[IntakesTable.createdAt].toInstant(),
    updatedAt = this[IntakesTable.updatedAt].toInstant(),
    deletedAt = this[IntakesTable.deletedAt]?.toInstant(),
)
