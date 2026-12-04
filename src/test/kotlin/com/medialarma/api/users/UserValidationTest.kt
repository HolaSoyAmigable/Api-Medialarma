package com.medialarma.api.users

import com.medialarma.api.common.AppException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UserValidationTest {

    @Test
    fun `el correo se normaliza a minusculas y sin espacios en los extremos`() {
        assertEquals("oscar@example.com", UserRules.normalizeEmail("  Oscar@Example.COM "))
    }

    @Test
    fun `valida el formato y la longitud del correo`() {
        assertNull(UserRules.emailIssue("oscar@example.com"))
        listOf("", "sin-arroba", "a@b", "a b@c.com", "@c.com", "a@@c.com").forEach {
            assertNotNull(UserRules.emailIssue(it), "debería rechazar '$it'")
        }
        assertNotNull(UserRules.emailIssue("a".repeat(250) + "@b.com"))
    }

    @Test
    fun `la contrasena se mide en bytes UTF-8 entre 8 y 72`() {
        assertNull(UserRules.passwordIssue("a".repeat(8)))
        assertNull(UserRules.passwordIssue("a".repeat(72)))
        assertNotNull(UserRules.passwordIssue("a".repeat(7)))
        assertNotNull(UserRules.passwordIssue("a".repeat(73)))
        // 'ñ' ocupa 2 bytes: 36 caracteres son 72 bytes (válido); 37 son 74 bytes (inválido)
        assertNull(UserRules.passwordIssue("ñ".repeat(36)))
        assertNotNull(UserRules.passwordIssue("ñ".repeat(37)))
    }

    @Test
    fun `el nombre visible va de 1 a 60 caracteres y no puede ser solo espacios`() {
        assertNull(UserRules.displayNameIssue(UserRules.normalizeDisplayName("Oscar")))
        assertNotNull(UserRules.displayNameIssue(UserRules.normalizeDisplayName("")))
        assertNotNull(UserRules.displayNameIssue(UserRules.normalizeDisplayName("    ")))
        assertNotNull(UserRules.displayNameIssue("a".repeat(61)))
    }

    @Test
    fun `la zona horaria debe ser un identificador conocido`() {
        assertNull(UserRules.timezoneIssue("America/Mexico_City"))
        assertNotNull(UserRules.timezoneIssue("Nope/Nowhere"))
        assertNotNull(UserRules.timezoneIssue(""))
    }

    @Test
    fun `actualizar perfil exige nombre y zona horaria validos`() {
        UpdateProfileRequest("Oscar", "America/Mexico_City").validate()

        val error = assertFailsWith<AppException.Validation> { UpdateProfileRequest().validate() }
        assertEquals(listOf("displayName", "timezone"), error.details.orEmpty().map { it.field })
    }
}