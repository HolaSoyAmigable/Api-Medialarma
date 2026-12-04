package com.medialarma.api.medications

import com.medialarma.api.common.NUL_CHAR_ISSUE
import com.medialarma.api.common.hasNulChar
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Reglas de los campos de medicamento (sección 7.9 del contrato). Cada función devuelve el problema o null. */
object MedicationRules {
    const val NAME_MAX = 100
    const val DOSAGE_MAX = 50
    const val NOTES_MAX = 500

    // yyyy-MM-dd estricto: LocalDate.parse por sí solo acepta años con signo y hasta nueve dígitos
    // ("+999999999-01-01"), que PostgreSQL no puede guardar.
    private val datePattern = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun nameIssue(name: String): String? = when {
        name.hasNulChar() -> NUL_CHAR_ISSUE
        name.length in 1..NAME_MAX -> null
        else -> "Debe tener entre 1 y $NAME_MAX caracteres"
    }

    fun dosageIssue(dosage: String): String? = when {
        dosage.hasNulChar() -> NUL_CHAR_ISSUE
        dosage.length in 1..DOSAGE_MAX -> null
        else -> "Debe tener entre 1 y $DOSAGE_MAX caracteres"
    }

    fun notesIssue(notes: String?): String? = when {
        notes == null -> null
        notes.hasNulChar() -> NUL_CHAR_ISSUE
        notes.length <= NOTES_MAX -> null
        else -> "Debe tener máximo $NOTES_MAX caracteres"
    }

    /** Solo acepta yyyy-MM-dd (año 0001 a 9999) con una fecha real (2026-02-30 se rechaza). */
    fun parseDate(raw: String): LocalDate? {
        if (!datePattern.matches(raw)) return null
        return try {
            LocalDate.parse(raw).takeIf { it.year >= 1 }
        } catch (e: DateTimeParseException) {
            null
        }
    }

    fun startDateIssue(start: LocalDate?): String? =
        if (start == null) "Debe tener el formato yyyy-MM-dd" else null

    /** [raw] es lo que envió el cliente (null = sin fecha de fin); [start] y [end] son los valores ya interpretados. */
    fun endDateIssue(raw: String?, start: LocalDate?, end: LocalDate?): String? = when {
        raw == null -> null
        end == null -> "Debe tener el formato yyyy-MM-dd"
        start != null && end.isBefore(start) -> "No puede ser anterior a startDate"
        else -> null
    }
}
