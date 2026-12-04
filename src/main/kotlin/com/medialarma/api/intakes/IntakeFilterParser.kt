package com.medialarma.api.intakes

import com.medialarma.api.common.AppException
import com.medialarma.api.common.FieldIssue
import com.medialarma.api.common.INSTANT_FORMAT_ISSUE
import com.medialarma.api.common.toInstantOrNull
import com.medialarma.api.common.toUuidOrNull
import java.time.Instant
import java.util.UUID

/** Lee los filtros medicationId, status, from y to de la URL y valida todos a la vez. */
object IntakeFilterParser {

    /** [param] devuelve el valor de un parámetro de la URL, o null si no viene. */
    fun parse(param: (String) -> String?): IntakeFilter {
        val issues = mutableListOf<FieldIssue>()
        var medicationId: UUID? = null
        var status: IntakeStatus? = null
        var from: Instant? = null
        var to: Instant? = null

        val rawMedication = param("medicationId")
        if (rawMedication != null) {
            medicationId = rawMedication.toUuidOrNull()
            if (medicationId == null) issues += FieldIssue("medicationId", "Debe ser un UUID válido")
        }

        val rawStatus = param("status")
        if (rawStatus != null) {
            status = IntakeStatus.fromText(rawStatus)
            if (status == null) issues += FieldIssue("status", IntakeRules.STATUS_ISSUE)
        }

        val rawFrom = param("from")
        if (rawFrom != null) {
            from = rawFrom.toInstantOrNull()
            if (from == null) issues += FieldIssue("from", INSTANT_FORMAT_ISSUE)
        }

        val rawTo = param("to")
        if (rawTo != null) {
            to = rawTo.toInstantOrNull()
            if (to == null) issues += FieldIssue("to", INSTANT_FORMAT_ISSUE)
        }

        if (issues.isNotEmpty()) throw AppException.Validation(issues)
        return IntakeFilter(medicationId, status, from, to)
    }
}
