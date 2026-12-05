package com.medialarma.api.medications

import com.medialarma.api.common.AppException
import com.medialarma.api.common.Page
import com.medialarma.api.common.SyncColumns
import com.medialarma.api.common.SyncCursor
import com.medialarma.api.common.SyncQuery
import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.fetchSyncPage
import com.medialarma.api.common.isForeignKeyViolation
import com.medialarma.api.common.isUniqueViolation
import com.medialarma.api.common.toUtcOffset
import com.medialarma.api.schedules.SchedulesTable
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.util.UUID

private val syncColumns = SyncColumns(
    userId = MedicationsTable.userId,
    id = MedicationsTable.id,
    updatedAt = MedicationsTable.updatedAt,
    deletedAt = MedicationsTable.deletedAt,
)

// Dentro de los bloques de Exposed, un nombre sin calificar se refiere al parámetro local y no a la columna:
// por eso las columnas siempre se escriben como MedicationsTable.xxx.
class ExposedMedicationRepository(private val database: Database) : MedicationRepository {

    companion object {
        /** Lee un medicamento por id sin filtrar por dueño. Solo se usa dentro de una transacción ya abierta. */
        fun selectMedication(id: UUID): Medication =
            MedicationsTable.selectAll().where { MedicationsTable.id eq id }.single().toMedication()
    }

    override suspend fun findById(userId: UUID, id: UUID, includeDeleted: Boolean): Medication? = database.dbQuery {
        MedicationsTable.selectAll()
            .where {
                val owned = (MedicationsTable.userId eq userId) and (MedicationsTable.id eq id)
                if (includeDeleted) owned else owned and MedicationsTable.deletedAt.isNull()
            }
            .singleOrNull()
            ?.toMedication()
    }

    override suspend fun create(userId: UUID, medication: Medication): Boolean =
        try {
            database.dbQuery {
                MedicationsTable.insert {
                    it[MedicationsTable.id] = medication.id
                    it[MedicationsTable.userId] = userId
                    it[MedicationsTable.name] = medication.name
                    it[MedicationsTable.dosage] = medication.dosage
                    it[MedicationsTable.notes] = medication.notes
                    it[MedicationsTable.startDate] = medication.startDate
                    it[MedicationsTable.endDate] = medication.endDate
                    it[MedicationsTable.active] = medication.active
                    it[MedicationsTable.createdAt] = medication.createdAt.toUtcOffset()
                    it[MedicationsTable.updatedAt] = medication.updatedAt.toUtcOffset()
                    it[MedicationsTable.deletedAt] = medication.deletedAt?.toUtcOffset()
                    it.writeExtras(medication.extras)
                }
            }
            true
        } catch (e: Exception) {
            when {
                e.isUniqueViolation() -> false
                // El usuario del token ya no existe (cuenta borrada): la sesión deja de ser válida.
                e.isForeignKeyViolation() -> throw AppException.Unauthorized(message = "La sesión ya no es válida")
                else -> throw e
            }
        }

    override suspend fun update(userId: UUID, id: UUID, input: MedicationInput, updatedAt: Instant): Medication? =
        database.dbQuery {
            val owned = (MedicationsTable.id eq id) and
                    (MedicationsTable.userId eq userId) and
                    MedicationsTable.deletedAt.isNull()
            val updated = MedicationsTable.update({ owned }) {
                it[MedicationsTable.name] = input.name
                it[MedicationsTable.dosage] = input.dosage
                it[MedicationsTable.notes] = input.notes
                it[MedicationsTable.startDate] = input.startDate
                it[MedicationsTable.endDate] = input.endDate
                it[MedicationsTable.active] = input.active
                it.writeExtras(input.extras)
                it[MedicationsTable.updatedAt] = updatedAt.toUtcOffset()
            }
            if (updated == 0) null else selectMedication(id)
        }

    override suspend fun softDelete(userId: UUID, id: UUID, at: Instant): Boolean = database.dbQuery {
        val now = at.toUtcOffset()
        val medicationFilter = (MedicationsTable.id eq id) and
                (MedicationsTable.userId eq userId) and
                MedicationsTable.deletedAt.isNull()
        val deleted = MedicationsTable.update({ medicationFilter }) {
            it[MedicationsTable.deletedAt] = now
            it[MedicationsTable.updatedAt] = now
        }
        if (deleted > 0) {
            // Misma transacción: o se borra todo o no se borra nada. Las tomas (intakes) no se tocan.
            val scheduleFilter = (SchedulesTable.medicationId eq id) and
                    (SchedulesTable.userId eq userId) and
                    SchedulesTable.deletedAt.isNull()
            SchedulesTable.update({ scheduleFilter }) {
                it[SchedulesTable.deletedAt] = now
                it[SchedulesTable.updatedAt] = now
            }
            // La foto de un medicamento borrado ya no se puede ver: se libera el espacio.
            MedicationPhotosTable.deleteWhere { MedicationPhotosTable.medicationId eq id }
        }
        deleted > 0
    }

    override suspend fun countActive(userId: UUID): Long = database.dbQuery {
        MedicationsTable.selectAll()
            .where { (MedicationsTable.userId eq userId) and MedicationsTable.deletedAt.isNull() }
            .count()
    }

    override suspend fun listChanges(userId: UUID, query: SyncQuery): Page<Medication> = database.dbQuery {
        MedicationsTable.fetchSyncPage<Medication>(
            columns = syncColumns,
            userId = userId,
            query = query,
            mapRow = { it.toMedication() },
            cursorOf = { SyncCursor(it.updatedAt, it.id) },
        )
    }
}

private fun ResultRow.toMedication() = Medication(
    id = this[MedicationsTable.id],
    name = this[MedicationsTable.name],
    dosage = this[MedicationsTable.dosage],
    notes = this[MedicationsTable.notes],
    startDate = this[MedicationsTable.startDate],
    endDate = this[MedicationsTable.endDate],
    active = this[MedicationsTable.active],
    createdAt = this[MedicationsTable.createdAt].toInstant(),
    updatedAt = this[MedicationsTable.updatedAt].toInstant(),
    deletedAt = this[MedicationsTable.deletedAt]?.toInstant(),
    photoUpdatedAt = this[MedicationsTable.photoUpdatedAt]?.toInstant(),
    extras = MedicationExtras(
        stock = this[MedicationsTable.stock],
        refillThreshold = this[MedicationsTable.refillThreshold],
        asNeeded = this[MedicationsTable.asNeeded],
        maxDailyDoses = this[MedicationsTable.maxDailyDoses],
        instructions = this[MedicationsTable.instructions].split(',').filter { it.isNotBlank() },
    ),
)

private fun UpdateBuilder<*>.writeExtras(extras: MedicationExtras) {
    this[MedicationsTable.stock] = extras.stock
    this[MedicationsTable.refillThreshold] = extras.refillThreshold
    this[MedicationsTable.asNeeded] = extras.asNeeded
    this[MedicationsTable.maxDailyDoses] = extras.maxDailyDoses
    this[MedicationsTable.instructions] = extras.instructions.joinToString(",")
}