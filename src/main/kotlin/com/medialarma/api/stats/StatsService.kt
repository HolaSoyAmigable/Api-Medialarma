package com.medialarma.api.stats

import com.medialarma.api.intakes.IntakeStatus
import java.util.UUID

class StatsService(private val stats: StatsRepository) {

    /** El rango ya llega validado (AdherenceRangeParser). Los totales generales se suman aquí, no en la base. */
    suspend fun adherence(userId: UUID, range: AdherenceRange): Adherence {
        val rows = stats.countByMedicationAndStatus(userId, range.from, range.to)

        val byMedication = rows
            .groupBy { it.medicationId }
            .map { (medicationId, medicationRows) ->
                val perStatus = medicationRows.groupBy({ it.status }, { it.count }).mapValues { it.value.sum() }
                val taken = perStatus[IntakeStatus.TAKEN] ?: 0L
                val skipped = perStatus[IntakeStatus.SKIPPED] ?: 0L
                val missed = perStatus[IntakeStatus.MISSED] ?: 0L
                val total = taken + skipped + missed
                MedicationAdherence(
                    medicationId = medicationId,
                    name = medicationRows.first().name,
                    total = total,
                    taken = taken,
                    skipped = skipped,
                    missed = missed,
                    adherencePercent = adherencePercent(taken, total),
                )
            }
            // Orden estable y legible: por nombre (sin distinguir mayúsculas) y, si empatan, por id.
            .sortedWith(compareBy<MedicationAdherence>({ it.name.lowercase() }, { it.medicationId.toString() }))

        val total = byMedication.sumOf { it.total }
        val taken = byMedication.sumOf { it.taken }
        return Adherence(
            range = range,
            total = total,
            taken = taken,
            skipped = byMedication.sumOf { it.skipped },
            missed = byMedication.sumOf { it.missed },
            adherencePercent = adherencePercent(taken, total),
            byMedication = byMedication,
        )
    }
}
