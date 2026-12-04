package com.medialarma.api.stats

import java.time.Instant
import java.util.UUID

/** Devuelve las filas que se le indiquen y recuerda con qué argumentos lo llamaron. */
class FakeStatsRepository(var rows: List<MedicationStatusCount> = emptyList()) : StatsRepository {
    var calls = 0
        private set
    var lastUserId: UUID? = null
        private set
    var lastFrom: Instant? = null
        private set
    var lastTo: Instant? = null
        private set

    override suspend fun countByMedicationAndStatus(userId: UUID, from: Instant, to: Instant): List<MedicationStatusCount> {
        calls++
        lastUserId = userId
        lastFrom = from
        lastTo = to
        return rows
    }
}
