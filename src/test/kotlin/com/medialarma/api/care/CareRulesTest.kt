package com.medialarma.api.care

import com.medialarma.api.medications.PhotoRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reglas puras de la Unidad 4: código de vínculo y validación de fotos (no necesitan base de datos). */
class CareRulesTest {

    @Test
    fun `el codigo se acepta en minusculas y con espacios o guiones`() {
        assertEquals("K7M2QX", CareService.normalizeCode("k7m 2qx"))
        assertEquals("K7M2QX", CareService.normalizeCode("K7M-2QX"))
    }

    @Test
    fun `el codigo rechaza largo incorrecto y caracteres ambiguos`() {
        assertNull(CareService.normalizeCode("K7M2Q"))
        assertNull(CareService.normalizeCode("K7M2QXA"))
        assertNull(CareService.normalizeCode("K0M2QX")) // 0 no está en el alfabeto
        assertNull(CareService.normalizeCode("KIM2QX")) // I tampoco
    }

    @Test
    fun `el alfabeto no tiene caracteres que se confundan`() {
        "0O1IL".forEach { assertFalse(it in CareService.CODE_ALPHABET, "No debe incluir $it") }
    }

    @Test
    fun `tipos de foto aceptados`() {
        assertEquals("image/jpeg", PhotoRules.normalizeContentType("image/jpeg"))
        assertEquals("image/jpeg", PhotoRules.normalizeContentType("IMAGE/JPG; charset=binary"))
        assertEquals("image/png", PhotoRules.normalizeContentType("image/png"))
        assertNull(PhotoRules.normalizeContentType("text/plain"))
        assertNull(PhotoRules.normalizeContentType(null))
    }

    @Test
    fun `la firma del archivo debe coincidir con el tipo declarado`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D)
        assertTrue(PhotoRules.matches("image/jpeg", jpeg))
        assertTrue(PhotoRules.matches("image/png", png))
        assertFalse(PhotoRules.matches("image/jpeg", png))
        assertFalse(PhotoRules.matches("image/png", byteArrayOf(0x89.toByte())))
    }
}
