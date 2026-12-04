package com.medialarma.api.schedules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DaysOfWeekTest {

    @Test
    fun `lunes a viernes es 31 y todos los dias es 127`() {
        assertEquals(31, DaysOfWeek.toMask(listOf(1, 2, 3, 4, 5)))
        assertEquals(127, DaysOfWeek.toMask(listOf(1, 2, 3, 4, 5, 6, 7)))
        assertEquals(DaysOfWeek.ALL_DAYS_MASK, DaysOfWeek.toMask((1..7).toList()))
    }

    @Test
    fun `cada dia ocupa su bit, con el lunes en el bit 0 y el domingo en el bit 6`() {
        assertEquals(1, DaysOfWeek.toMask(listOf(1)))
        assertEquals(2, DaysOfWeek.toMask(listOf(2)))
        assertEquals(64, DaysOfWeek.toMask(listOf(7)))
        assertEquals(96, DaysOfWeek.toMask(listOf(6, 7)))
    }

    @Test
    fun `el orden de entrada no importa y los repetidos no cambian la mascara`() {
        assertEquals(DaysOfWeek.toMask(listOf(1, 3, 5)), DaysOfWeek.toMask(listOf(5, 1, 3)))
        assertEquals(DaysOfWeek.toMask(listOf(1, 3)), DaysOfWeek.toMask(listOf(1, 3, 3, 1)))
    }

    @Test
    fun `de mascara a dias devuelve una lista ascendente`() {
        assertEquals(listOf(1, 2, 3, 4, 5), DaysOfWeek.fromMask(31))
        assertEquals(listOf(6, 7), DaysOfWeek.fromMask(96))
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), DaysOfWeek.fromMask(127))
        assertEquals(listOf(4), DaysOfWeek.fromMask(8))
    }

    @Test
    fun `las 127 mascaras posibles hacen el viaje de ida y vuelta sin perder nada`() {
        for (mask in 1..127) {
            assertEquals(mask, DaysOfWeek.toMask(DaysOfWeek.fromMask(mask)), "mascara $mask")
        }
    }

    @Test
    fun `un dia fuera de 1 a 7 es un error de programacion`() {
        assertFailsWith<IllegalArgumentException> { DaysOfWeek.toMask(listOf(0)) }
        assertFailsWith<IllegalArgumentException> { DaysOfWeek.toMask(listOf(8)) }
    }
}
