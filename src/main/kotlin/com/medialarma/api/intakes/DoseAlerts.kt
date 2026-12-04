package com.medialarma.api.intakes

import java.util.UUID

/**
 * Se llama cada vez que una toma se crea o cambia de estado. La implementación real (push/) avisa a los
 * cuidadores cuando el paciente omite u olvida una toma; aquí solo está el contrato para no depender de Firebase.
 */
fun interface DoseAlerts {
    /** [previousStatus] es null si la toma es nueva. No debe bloquear ni fallar: la toma ya está guardada. */
    fun onIntakeSaved(patientId: UUID, intake: Intake, previousStatus: IntakeStatus?)

    companion object {
        val None = DoseAlerts { _, _, _ -> }
    }
}
