package com.medialarma.api.care

import java.time.Instant
import java.util.UUID

interface CareRepository {
    /**
     * Guarda el código nuevo del paciente y borra los anteriores (solo queda uno vigente) y los vencidos de todos.
     * Devuelve false si el código ya lo tiene otro paciente (el servicio genera otro).
     */
    suspend fun replaceCode(code: LinkCode, now: Instant): Boolean

    /** El código si existe y no ha vencido; no lo consume. */
    suspend fun findValidCode(code: String, now: Instant): LinkCode?

    /** Borra el código (un solo uso). Devuelve false si otra petición lo usó primero. */
    suspend fun consumeCode(code: String): Boolean

    /** Devuelve false si ya estaban vinculados. */
    suspend fun link(patientId: UUID, caregiverId: UUID, at: Instant): Boolean

    /** Devuelve false si no estaban vinculados. */
    suspend fun unlink(patientId: UUID, caregiverId: UUID): Boolean

    suspend fun isLinked(patientId: UUID, caregiverId: UUID): Boolean

    /** Cuidadores del paciente, del vínculo más antiguo al más reciente. */
    suspend fun caregiversOf(patientId: UUID): List<LinkedUser>

    /** Pacientes del cuidador, ordenados por nombre. */
    suspend fun patientsOf(caregiverId: UUID): List<LinkedUser>

    /** Tomas no borradas del paciente con scheduledAt en [from, to), de la más reciente a la más antigua. */
    suspend fun patientIntakes(patientId: UUID, from: Instant, to: Instant, limit: Int): List<PatientIntake>
}
