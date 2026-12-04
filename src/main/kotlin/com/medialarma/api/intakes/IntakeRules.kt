package com.medialarma.api.intakes

import com.medialarma.api.common.INSTANT_FORMAT_ISSUE
import java.time.Instant

/** Reglas de los campos de toma (sección 7.7 del contrato). Cada función devuelve el problema o null. */
object IntakeRules {
    const val STATUS_ISSUE = "Debe ser TAKEN, SKIPPED o MISSED"

    /**
     * takenAt es obligatorio si el estado es TAKEN y debe ser null en los demás casos.
     * [raw] es el texto recibido y [parsed] su lectura (null si no era un instante válido).
     */
    fun takenAtIssue(status: IntakeStatus?, raw: String?, parsed: Instant?): String? = when {
        raw != null && parsed == null -> INSTANT_FORMAT_ISSUE
        status == IntakeStatus.TAKEN && raw == null -> "Es obligatorio cuando el estado es TAKEN"
        status != null && status != IntakeStatus.TAKEN && raw != null -> "Debe ser null cuando el estado no es TAKEN"
        else -> null
    }
}
