package com.medialarma.api.stats

import com.medialarma.api.common.AppException
import com.medialarma.api.common.FieldIssue
import com.medialarma.api.common.INSTANT_FORMAT_ISSUE
import com.medialarma.api.common.toInstantOrNull
import java.time.Duration
import java.time.Instant

/** Lee y valida los parámetros from y to de GET /stats/adherence. Reporta todos los problemas a la vez. */
object AdherenceRangeParser {
    /** Máximo del contrato (sección 7.8). */
    const val MAX_DAYS = 366L

    /** [param] devuelve el valor de un parámetro de la URL, o null si no viene. */
    fun parse(param: (String) -> String?): AdherenceRange {
        val issues = mutableListOf<FieldIssue>()
        val from = readInstant("from", param("from"), issues)
        val to = readInstant("to", param("to"), issues)

        if (from != null && to != null) {
            if (!to.isAfter(from)) {
                issues += FieldIssue("to", "Debe ser posterior a from")
            } else if (Duration.between(from, to) > Duration.ofDays(MAX_DAYS)) {
                issues += FieldIssue("to", "El rango no puede superar $MAX_DAYS días")
            }
        }

        if (issues.isNotEmpty()) throw AppException.Validation(issues)
        return AdherenceRange(requireNotNull(from), requireNotNull(to))
    }

    private fun readInstant(name: String, raw: String?, issues: MutableList<FieldIssue>): Instant? {
        if (raw == null) {
            issues += FieldIssue(name, "Es obligatorio")
            return null
        }
        val instant = raw.toInstantOrNull()
        if (instant == null) issues += FieldIssue(name, INSTANT_FORMAT_ISSUE)
        return instant
    }
}
