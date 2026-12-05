package com.medialarma.api.push

import com.medialarma.api.common.nowUtc
import com.medialarma.api.devices.DeviceRepository
import com.medialarma.api.intakes.DoseAlerts
import com.medialarma.api.intakes.Intake
import com.medialarma.api.intakes.IntakeStatus
import com.medialarma.api.medications.MedicationRepository
import com.medialarma.api.users.UserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Avisa a los cuidadores cuando el paciente OMITE (SKIPPED) u OLVIDA (MISSED) una toma.
 * El envío corre en segundo plano: la respuesta de POST/PUT /intakes no espera a Firebase y un fallo del push
 * nunca afecta a la toma, que ya está guardada.
 */
class DoseAlertNotifier(
    private val users: UserRepository,
    private val medications: MedicationRepository,
    private val devices: DeviceRepository,
    private val sender: PushSender,
    private val clock: Clock,
    private val scope: CoroutineScope,
) : DoseAlerts {
    private val log = LoggerFactory.getLogger(DoseAlertNotifier::class.java)

    override fun onIntakeSaved(patientId: UUID, intake: Intake, previousStatus: IntakeStatus?) {
        if (intake.status == IntakeStatus.TAKEN) return
        // Una toma vieja que llega tarde (el teléfono estuvo sin conexión días) ya no es un aviso útil.
        if (intake.scheduledAt.isBefore(clock.nowUtc().minus(MAX_AGE))) return
        scope.launch {
            try {
                notifyCaregivers(patientId, intake)
            } catch (e: Exception) {
                log.warn("No se pudo enviar el aviso push de la toma {}", intake.id, e)
            }
        }
    }

    private suspend fun notifyCaregivers(patientId: UUID, intake: Intake) {
        val tokens = devices.caregiverTokens(patientId)
        if (tokens.isEmpty()) return
        val patient = users.findById(patientId) ?: return
        val medication = medications.findById(patientId, intake.medicationId, includeDeleted = true)
        val zone = runCatching { ZoneId.of(patient.timezone) }.getOrDefault(ZoneId.of("UTC"))
        val time = intake.scheduledAt.atZone(zone).format(HOUR)

        val verb = if (intake.status == IntakeStatus.MISSED) "olvidó" else "omitió"
        val message = PushMessage(
            title = "${patient.displayName} $verb una toma",
            body = "${medication?.name ?: "Un medicamento"} de las $time",
            data = buildMap {
                put("type", TYPE_DOSE_NOT_TAKEN)
                put("patientId", patientId.toString())
                put("intakeId", intake.id.toString())
                // Con la app abierta, el aviso agrega el botón "Llamar" con este número.
                patient.phone?.let { put("patientPhone", it) }
            },
        )
        val invalid = sender.send(tokens, message)
        devices.deleteTokens(invalid)
    }

    companion object {
        /** Mismo valor que espera la app (CaregiverAlertNotifier.TYPE_DOSE_NOT_TAKEN). */
        const val TYPE_DOSE_NOT_TAKEN = "dose_not_taken"
        val MAX_AGE: Duration = Duration.ofHours(24)
        private val HOUR: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
