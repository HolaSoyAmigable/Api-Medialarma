package com.medialarma.api.care

import com.medialarma.api.intakes.IntakeStatus
import java.time.Instant
import java.util.UUID

/** Código que el paciente comparte con su cuidador. */
data class LinkCode(val code: String, val patientId: UUID, val expiresAt: Instant)

/** Cuenta vinculada: un cuidador (visto por el paciente) o un paciente (visto por el cuidador). */
data class LinkedUser(
    val id: UUID,
    val displayName: String,
    val email: String,
    val linkedAt: Instant,
    /** Teléfono que la cuenta compartió en su perfil (para "Llamar"); null si no tiene. */
    val phone: String? = null,
)

/** Toma de un paciente vista por su cuidador: con el nombre del medicamento y sin datos de sincronización. */
data class PatientIntake(
    val id: UUID,
    val medicationId: UUID,
    val medicationName: String,
    val scheduledAt: Instant,
    val status: IntakeStatus,
    val takenAt: Instant?,
)
