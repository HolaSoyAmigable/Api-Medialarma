package com.medialarma.api.stats

import kotlinx.serialization.Serializable

// Sin valores por defecto: así adherencePercent (null cuando no hay tomas) sí aparece en el JSON.
@Serializable
data class AdherenceResponse(
    val from: String,
    val to: String,
    val total: Long,
    val taken: Long,
    val skipped: Long,
    val missed: Long,
    val adherencePercent: Double?,
    val byMedication: List<MedicationAdherenceResponse>,
)

@Serializable
data class MedicationAdherenceResponse(
    val medicationId: String,
    val name: String,
    val total: Long,
    val taken: Long,
    val adherencePercent: Double?,
)

fun Adherence.toResponse() = AdherenceResponse(
    from = range.from.toString(),
    to = range.to.toString(),
    total = total,
    taken = taken,
    skipped = skipped,
    missed = missed,
    adherencePercent = adherencePercent,
    byMedication = byMedication.map {
        MedicationAdherenceResponse(
            medicationId = it.medicationId.toString(),
            name = it.name,
            total = it.total,
            taken = it.taken,
            adherencePercent = it.adherencePercent,
        )
    },
)
