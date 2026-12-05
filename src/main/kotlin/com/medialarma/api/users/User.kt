package com.medialarma.api.users

import java.time.Instant
import java.util.UUID

data class User(
    val id: UUID,
    val email: String,
    val displayName: String,
    val timezone: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val role: Role = Role.PATIENT,
    /** Teléfono opcional; solo lo ven las cuentas vinculadas (botón "Llamar"). */
    val phone: String? = null,
)

/** PATIENT toma medicamentos; CAREGIVER acompaña a uno o varios pacientes (solo consulta). */
enum class Role {
    PATIENT,
    CAREGIVER;

    companion object {
        /** Distingue mayúsculas, igual que los estados de las tomas: "patient" no es válido. */
        fun fromText(raw: String): Role? = entries.firstOrNull { it.name == raw }
    }
}