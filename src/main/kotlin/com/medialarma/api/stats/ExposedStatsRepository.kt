package com.medialarma.api.stats

import com.medialarma.api.common.dbQuery
import com.medialarma.api.common.toUtcOffset
import com.medialarma.api.intakes.IntakeStatus
import com.medialarma.api.intakes.IntakesTable
import com.medialarma.api.medications.MedicationsTable
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import java.time.Instant
import java.util.UUID

class ExposedStatsRepository(private val database: Database) : StatsRepository {

    /**
     * SELECT i.medication_id, m.name, i.status, COUNT(i.id)
     * FROM intakes i JOIN medications m ON m.id = i.medication_id
     * WHERE i.user_id = ? AND i.deleted_at IS NULL AND i.scheduled_at >= ? AND i.scheduled_at < ?
     *   AND m.as_needed = FALSE   -- los medicamentos "según necesidad" no tienen tomas programadas que cumplir
     * GROUP BY i.medication_id, m.name, i.status
     *
     * Exposed no tiene COUNT(*) FILTER (WHERE ...), así que se agrupa también por estado y el servicio
     * reparte los conteos por columna. Sigue siendo una sola consulta, apoyada en ix_intake_user_date.
     */
    override suspend fun countByMedicationAndStatus(
        userId: UUID,
        from: Instant,
        to: Instant,
    ): List<MedicationStatusCount> = database.dbQuery {
        val count = IntakesTable.id.count()
        IntakesTable
            .join(MedicationsTable, JoinType.INNER, IntakesTable.medicationId, MedicationsTable.id)
            .select(IntakesTable.medicationId, MedicationsTable.name, IntakesTable.status, count)
            .where {
                (IntakesTable.userId eq userId) and
                        IntakesTable.deletedAt.isNull() and
                        (IntakesTable.scheduledAt greaterEq from.toUtcOffset()) and
                        (IntakesTable.scheduledAt less to.toUtcOffset()) and
                        (MedicationsTable.asNeeded eq false)
            }
            .groupBy(IntakesTable.medicationId, MedicationsTable.name, IntakesTable.status)
            .map { row ->
                MedicationStatusCount(
                    medicationId = row[IntakesTable.medicationId],
                    name = row[MedicationsTable.name],
                    status = IntakeStatus.valueOf(row[IntakesTable.status]),
                    count = row[count],
                )
            }
    }
}
