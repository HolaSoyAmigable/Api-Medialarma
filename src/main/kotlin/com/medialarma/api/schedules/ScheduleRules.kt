package com.medialarma.api.schedules

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/** Reglas de los campos de horario (sección 7.9 del contrato). Cada función devuelve el problema o null. */
object ScheduleRules {
    /** Cuota por medicamento (QUOTA_EXCEEDED). */
    const val MAX_PER_MEDICATION = 12

    // HH:mm de 24 horas, estricto: acepta "08:00" y rechaza "8:00", "24:00" y "08:00:30".
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(ResolverStyle.STRICT)

    fun parseTime(raw: String): LocalTime? =
        try {
            LocalTime.parse(raw, timeFormat)
        } catch (e: DateTimeParseException) {
            null
        }

    fun formatTime(time: LocalTime): String = time.format(timeFormat)

    /** [time] es el resultado de [parseTime]: null significa que el texto no era válido. */
    fun timeIssue(time: LocalTime?): String? =
        if (time == null) "Debe tener el formato HH:mm de 24 horas" else null

    fun daysIssue(days: List<Int>): String? = when {
        days.isEmpty() -> "Debe tener al menos un día"
        days.any { it !in DaysOfWeek.FIRST_DAY..DaysOfWeek.LAST_DAY } ->
            "Los días deben ser enteros de 1 (lunes) a 7 (domingo)"
        days.size != days.toSet().size -> "No puede tener días repetidos"
        else -> null
    }
}
