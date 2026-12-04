package com.medialarma.api.stats

import java.time.Instant
import java.util.UUID

interface StatsRepository {
    /**
     * Cuenta las tomas no borradas del usuario con scheduledAt en [from, to), agrupadas por medicamento y estado.
     * Una sola consulta agregada; incluye medicamentos ya borrados (el historial se conserva).
     * No devuelve filas para las combinaciones sin tomas.
     */
    suspend fun countByMedicationAndStatus(userId: UUID, from: Instant, to: Instant): List<MedicationStatusCount>
}
