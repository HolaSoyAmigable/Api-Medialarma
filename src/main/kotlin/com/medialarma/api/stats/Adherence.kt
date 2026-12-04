package com.medialarma.api.stats

import com.medialarma.api.intakes.IntakeStatus
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.util.UUID

/** Rango de fechas de la consulta, sobre scheduledAt: [from] inclusivo y [to] exclusivo. */
data class AdherenceRange(val from: Instant, val to: Instant)

/** Fila del resultado agrupado de la base: cuántas tomas de un medicamento tienen un estado. */
data class MedicationStatusCount(
    val medicationId: UUID,
    val name: String,
    val status: IntakeStatus,
    val count: Long,
)

data class MedicationAdherence(
    val medicationId: UUID,
    val name: String,
    val total: Long,
    val taken: Long,
    val skipped: Long,
    val missed: Long,
    val adherencePercent: Double?,
)

data class Adherence(
    val range: AdherenceRange,
    val total: Long,
    val taken: Long,
    val skipped: Long,
    val missed: Long,
    val adherencePercent: Double?,
    val byMedication: List<MedicationAdherence>,
)

/**
 * adherencePercent = tomadas / total * 100, redondeado a un decimal (mitad hacia arriba).
 * Es null cuando el total es 0. Se calcula con BigDecimal para que 6.25 dé 6.3 y no dependa del redondeo binario.
 */
fun adherencePercent(taken: Long, total: Long): Double? {
    if (total == 0L) return null
    return BigDecimal(taken)
        .multiply(BigDecimal(100))
        .divide(BigDecimal(total), 1, RoundingMode.HALF_UP)
        .toDouble()
}
