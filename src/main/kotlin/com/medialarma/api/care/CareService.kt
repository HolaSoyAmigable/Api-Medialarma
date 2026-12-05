package com.medialarma.api.care

import com.medialarma.api.common.AppException
import com.medialarma.api.common.FieldIssue
import com.medialarma.api.common.nowUtc
import com.medialarma.api.stats.Adherence
import com.medialarma.api.stats.AdherenceRange
import com.medialarma.api.stats.StatsService
import com.medialarma.api.users.Role
import com.medialarma.api.users.User
import com.medialarma.api.users.UserRepository
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.util.UUID

/**
 * Vínculo paciente-cuidador. El paciente genera un código de 6 caracteres (24 horas, un solo uso) y el cuidador lo
 * escribe para vincularse. El cuidador solo puede CONSULTAR a sus pacientes: cumplimiento y tomas, nunca modificar.
 */
class CareService(
    private val care: CareRepository,
    private val users: UserRepository,
    private val stats: StatsService,
    private val clock: Clock,
) {
    private val random = SecureRandom()

    // ---------------------------------------------------------------- paciente

    suspend fun createCode(userId: UUID): LinkCode {
        requireRole(userId, Role.PATIENT)
        val now = clock.nowUtc()
        repeat(MAX_CODE_ATTEMPTS) {
            val code = LinkCode(newCode(), userId, now.plus(CODE_TTL))
            if (care.replaceCode(code, now)) return code
        }
        // Con 31^6 combinaciones, fallar varias veces seguidas es prácticamente imposible.
        throw IllegalStateException("No se pudo generar un código de vínculo único")
    }

    suspend fun caregivers(userId: UUID): List<LinkedUser> {
        requireRole(userId, Role.PATIENT)
        return care.caregiversOf(userId)
    }

    /** Idempotente: quitar a alguien que ya no estaba vinculado también termina bien. */
    suspend fun removeCaregiver(userId: UUID, caregiverId: UUID) {
        requireRole(userId, Role.PATIENT)
        care.unlink(patientId = userId, caregiverId = caregiverId)
    }

    // ---------------------------------------------------------------- cuidador

    suspend fun patients(userId: UUID): List<LinkedUser> {
        requireRole(userId, Role.CAREGIVER)
        return care.patientsOf(userId)
    }

    suspend fun linkPatient(userId: UUID, rawCode: String): LinkedUser {
        requireRole(userId, Role.CAREGIVER)
        val code = normalizeCode(rawCode)
            ?: throw AppException.Validation(listOf(FieldIssue("code", "Debe tener 6 letras o números")))
        val now = clock.nowUtc()
        val found = care.findValidCode(code, now) ?: throw invalidCode()
        if (care.isLinked(found.patientId, userId)) {
            throw AppException.Conflict("ALREADY_LINKED", "Ya acompañas a este paciente")
        }
        // Un solo uso: si otra petición lo consumió justo antes, este intento ya no vale.
        if (!care.consumeCode(code)) throw invalidCode()
        if (!care.link(found.patientId, userId, now)) {
            throw AppException.Conflict("ALREADY_LINKED", "Ya acompañas a este paciente")
        }
        val patient = users.findById(found.patientId) ?: throw invalidCode()
        return LinkedUser(patient.id, patient.displayName, patient.email, now, patient.phone)
    }

    /** Idempotente, igual que removeCaregiver. */
    suspend fun removePatient(userId: UUID, patientId: UUID) {
        requireRole(userId, Role.CAREGIVER)
        care.unlink(patientId = patientId, caregiverId = userId)
    }

    suspend fun patientAdherence(userId: UUID, patientId: UUID, range: AdherenceRange): Adherence {
        requireLinkedPatient(userId, patientId)
        return stats.adherence(patientId, range)
    }

    suspend fun patientIntakes(userId: UUID, patientId: UUID, range: AdherenceRange): List<PatientIntake> {
        requireLinkedPatient(userId, patientId)
        return care.patientIntakes(patientId, range.from, range.to, MAX_PATIENT_INTAKES)
    }

    // ---------------------------------------------------------------- reglas

    private suspend fun requireRole(userId: UUID, role: Role): User {
        val user = users.findById(userId) ?: throw AppException.Unauthorized(message = "La sesión ya no es válida")
        if (user.role != role) {
            val who = if (role == Role.PATIENT) "pacientes" else "cuidadores"
            throw AppException.Forbidden(message = "Esta función es solo para $who")
        }
        return user
    }

    /** Un paciente no vinculado se trata como inexistente (404): no se revela si la cuenta existe. */
    private suspend fun requireLinkedPatient(userId: UUID, patientId: UUID) {
        requireRole(userId, Role.CAREGIVER)
        if (!care.isLinked(patientId, userId)) throw AppException.NotFound("Paciente")
    }

    private fun newCode(): String = buildString {
        repeat(CODE_LENGTH) { append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)]) }
    }

    private fun invalidCode() = AppException.BadRequest("INVALID_LINK_CODE", "El código no existe o ya venció")

    companion object {
        /** Sin 0/O, 1/I/L: así el código se puede dictar por teléfono sin confusiones. */
        const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        const val CODE_LENGTH = 6
        val CODE_TTL: Duration = Duration.ofHours(24)
        const val MAX_PATIENT_INTAKES = 500
        private const val MAX_CODE_ATTEMPTS = 5

        /** Acepta "k7m 2qx" o "K7M-2QX": quita espacios y guiones y pasa a mayúsculas. Null si no es válido. */
        fun normalizeCode(raw: String): String? {
            val clean = raw.filterNot { it == ' ' || it == '-' }.uppercase()
            return clean.takeIf { it.length == CODE_LENGTH && it.all { c -> c in CODE_ALPHABET } }
        }
    }
}
