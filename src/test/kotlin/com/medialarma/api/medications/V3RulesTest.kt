package com.medialarma.api.medications

import com.medialarma.api.users.UserRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Reglas de la V3: inventario, "según necesidad", instrucciones y teléfono. */
class V3RulesTest {

    @Test
    fun `inventario y umbral aceptan null y rangos validos`() {
        assertNull(MedicationRules.stockIssue(null))
        assertNull(MedicationRules.stockIssue(0))
        assertNull(MedicationRules.stockIssue(9999))
        assertNotNull(MedicationRules.stockIssue(-1))
        assertNotNull(MedicationRules.stockIssue(10000))
        assertNull(MedicationRules.refillThresholdIssue(5))
        assertNotNull(MedicationRules.refillThresholdIssue(1000))
    }

    @Test
    fun `maximo diario de 1 a 24`() {
        assertNull(MedicationRules.maxDailyDosesIssue(null))
        assertNull(MedicationRules.maxDailyDosesIssue(1))
        assertNotNull(MedicationRules.maxDailyDosesIssue(0))
        assertNotNull(MedicationRules.maxDailyDosesIssue(25))
    }

    @Test
    fun `instrucciones solo de la lista y sin repetir`() {
        assertNull(MedicationRules.instructionsIssue(emptyList()))
        assertNull(MedicationRules.instructionsIssue(listOf("WITH_FOOD", "BEFORE_BED")))
        assertNotNull(MedicationRules.instructionsIssue(listOf("with_food")))
        assertNotNull(MedicationRules.instructionsIssue(listOf("WITH_FOOD", "WITH_FOOD")))
    }

    @Test
    fun `telefono opcional con formato flexible`() {
        assertNull(UserRules.normalizePhone("   "))
        assertEquals("961 123 4567", UserRules.normalizePhone(" 961 123 4567 "))
        assertNull(UserRules.phoneIssue(null))
        assertNull(UserRules.phoneIssue("+52 (961) 123-4567"))
        assertNotNull(UserRules.phoneIssue("12345"))       // muy corto
        assertNotNull(UserRules.phoneIssue("961-ABC-4567")) // letras
        assertNotNull(UserRules.phoneIssue("+52 961 123 4567 89012")) // más de 20 caracteres
    }
}
