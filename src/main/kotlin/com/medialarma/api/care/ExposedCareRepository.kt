package com.medialarma.api.care

import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.isUniqueViolation
import com.medialarma.api.common.toUtcOffset
import com.medialarma.api.intakes.IntakeStatus
import com.medialarma.api.intakes.IntakesTable
import com.medialarma.api.medications.MedicationsTable
import com.medialarma.api.users.UsersTable
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Instant
import java.util.UUID

// Las columnas siempre se escriben con su tabla (LinkCodesTable.code...): dentro de los bloques de Exposed un
// nombre sin calificar se refiere al parámetro de la función.
class ExposedCareRepository(private val database: Database) : CareRepository {

    override suspend fun replaceCode(code: LinkCode, now: Instant): Boolean =
        try {
            database.dbQuery {
                val nowOffset = now.toUtcOffset()
                LinkCodesTable.deleteWhere {
                    (LinkCodesTable.patientId eq code.patientId) or (LinkCodesTable.expiresAt lessEq nowOffset)
                }
                LinkCodesTable.insert {
                    it[LinkCodesTable.code] = code.code
                    it[LinkCodesTable.patientId] = code.patientId
                    it[LinkCodesTable.expiresAt] = code.expiresAt.toUtcOffset()
                    it[LinkCodesTable.createdAt] = nowOffset
                }
            }
            true
        } catch (e: Exception) {
            if (e.isUniqueViolation()) false else throw e
        }

    override suspend fun findValidCode(code: String, now: Instant): LinkCode? = database.dbQuery {
        LinkCodesTable.selectAll()
            .where { (LinkCodesTable.code eq code) and (LinkCodesTable.expiresAt greater now.toUtcOffset()) }
            .singleOrNull()
            ?.let {
                LinkCode(it[LinkCodesTable.code], it[LinkCodesTable.patientId], it[LinkCodesTable.expiresAt].toInstant())
            }
    }

    override suspend fun consumeCode(code: String): Boolean = database.dbQuery {
        LinkCodesTable.deleteWhere { LinkCodesTable.code eq code } > 0
    }

    override suspend fun link(patientId: UUID, caregiverId: UUID, at: Instant): Boolean =
        try {
            database.dbQuery {
                CaregiverLinksTable.insert {
                    it[CaregiverLinksTable.patientId] = patientId
                    it[CaregiverLinksTable.caregiverId] = caregiverId
                    it[CaregiverLinksTable.createdAt] = at.toUtcOffset()
                }
            }
            true
        } catch (e: Exception) {
            if (e.isUniqueViolation()) false else throw e
        }

    override suspend fun unlink(patientId: UUID, caregiverId: UUID): Boolean = database.dbQuery {
        CaregiverLinksTable.deleteWhere {
            (CaregiverLinksTable.patientId eq patientId) and (CaregiverLinksTable.caregiverId eq caregiverId)
        } > 0
    }

    override suspend fun isLinked(patientId: UUID, caregiverId: UUID): Boolean = database.dbQuery {
        CaregiverLinksTable.selectAll()
            .where { (CaregiverLinksTable.patientId eq patientId) and (CaregiverLinksTable.caregiverId eq caregiverId) }
            .count() > 0
    }

    override suspend fun caregiversOf(patientId: UUID): List<LinkedUser> = database.dbQuery {
        CaregiverLinksTable
            .join(UsersTable, JoinType.INNER, CaregiverLinksTable.caregiverId, UsersTable.id)
            .selectAll()
            .where { CaregiverLinksTable.patientId eq patientId }
            .orderBy(CaregiverLinksTable.createdAt to SortOrder.ASC)
            .map { it.toLinkedUser() }
    }

    override suspend fun patientsOf(caregiverId: UUID): List<LinkedUser> = database.dbQuery {
        CaregiverLinksTable
            .join(UsersTable, JoinType.INNER, CaregiverLinksTable.patientId, UsersTable.id)
            .selectAll()
            .where { CaregiverLinksTable.caregiverId eq caregiverId }
            .map { it.toLinkedUser() }
            .sortedWith(compareBy({ it.displayName.lowercase() }, { it.id.toString() }))
    }

    override suspend fun patientIntakes(patientId: UUID, from: Instant, to: Instant, limit: Int): List<PatientIntake> =
        database.dbQuery {
            // Incluye tomas de medicamentos ya borrados: el historial del paciente se conserva.
            IntakesTable
                .join(MedicationsTable, JoinType.INNER, IntakesTable.medicationId, MedicationsTable.id)
                .select(
                    IntakesTable.id, IntakesTable.medicationId, MedicationsTable.name,
                    IntakesTable.scheduledAt, IntakesTable.status, IntakesTable.takenAt,
                )
                .where {
                    (IntakesTable.userId eq patientId) and
                            IntakesTable.deletedAt.isNull() and
                            (IntakesTable.scheduledAt greaterEq from.toUtcOffset()) and
                            (IntakesTable.scheduledAt less to.toUtcOffset())
                }
                .orderBy(IntakesTable.scheduledAt to SortOrder.DESC, IntakesTable.id to SortOrder.ASC)
                .limit(limit)
                .map {
                    PatientIntake(
                        id = it[IntakesTable.id],
                        medicationId = it[IntakesTable.medicationId],
                        medicationName = it[MedicationsTable.name],
                        scheduledAt = it[IntakesTable.scheduledAt].toInstant(),
                        status = IntakeStatus.valueOf(it[IntakesTable.status]),
                        takenAt = it[IntakesTable.takenAt]?.toInstant(),
                    )
                }
        }
}

private fun ResultRow.toLinkedUser() = LinkedUser(
    id = this[UsersTable.id],
    displayName = this[UsersTable.displayName],
    email = this[UsersTable.email],
    linkedAt = this[CaregiverLinksTable.createdAt].toInstant(),
    phone = this[UsersTable.phone],
)
