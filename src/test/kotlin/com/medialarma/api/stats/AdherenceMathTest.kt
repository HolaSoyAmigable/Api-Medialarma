package com.medialarma.api.stats

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AdherenceMathTest {

    @Test
    fun `el ejemplo del contrato da 90 punto 5`() {
        assertEquals(90.5, adherencePercent(taken = 38, total = 42))
    }

    @Test
    fun `sin tomas el porcentaje es null, no cero`() {
        assertNull(adherencePercent(taken = 0, total = 0))
    }

    @Test
    fun `los extremos son 0 y 100`() {
        assertEquals(0.0, adherencePercent(taken = 0, total = 5))
        assertEquals(100.0, adherencePercent(taken = 5, total = 5))
    }

    @Test
    fun `redondea a un decimal`() {
        assertEquals(33.3, adherencePercent(1, 3))
        assertEquals(66.7, adherencePercent(2, 3))
        assertEquals(16.7, adherencePercent(1, 6))
        assertEquals(83.3, adherencePercent(5, 6))
    }

    @Test
    fun `la mitad exacta se redondea hacia arriba`() {
        // 1/16 = 6.25 exacto: debe dar 6.3, no 6.2.
        assertEquals(6.3, adherencePercent(1, 16))
        assertEquals(12.5, adherencePercent(1, 8))
    }
}
