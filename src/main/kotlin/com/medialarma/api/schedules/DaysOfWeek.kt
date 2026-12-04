package com.medialarma.api.schedules

/**
 * Conversión entre la lista de días del JSON (enteros ISO, 1 = lunes ... 7 = domingo) y la máscara de bits
 * que se guarda en la base (lunes = bit 0 ... domingo = bit 6).
 * Ejemplos: lunes a viernes = 31, sábado y domingo = 96, todos los días = 127.
 */
object DaysOfWeek {
    const val FIRST_DAY = 1
    const val LAST_DAY = 7
    const val ALL_DAYS_MASK = 127

    /** Los días deben estar entre 1 y 7 (ya validados); los repetidos no cambian el resultado. */
    fun toMask(days: Collection<Int>): Int {
        var mask = 0
        for (day in days) {
            require(day in FIRST_DAY..LAST_DAY) { "Día fuera de rango: $day" }
            mask = mask or (1 shl (day - 1))
        }
        return mask
    }

    /** Devuelve los días encendidos en la máscara, de lunes (1) a domingo (7). */
    fun fromMask(mask: Int): List<Int> =
        (FIRST_DAY..LAST_DAY).filter { day -> mask and (1 shl (day - 1)) != 0 }
}
