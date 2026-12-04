package com.medialarma.api.auth

import com.medialarma.api.common.AppException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RegisterRequestValidationTest {

    private val valid = RegisterRequest(
        email = "oscar@example.com",
        password = "UnaClaveSegura123",
        displayName = "Oscar",
        timezone = "America/Mexico_City",
    )

    @Test
    fun `una peticion valida no lanza errores`() {
        valid.validate()
    }

    @Test
    fun `la zona horaria es opcional`() {
        valid.copy(timezone = null).validate()
    }

    @Test
    fun `un cuerpo vacio reporta los campos obligatorios`() {
        val error = assertFailsWith<AppException.Validation> { RegisterRequest().validate() }
        assertEquals(listOf("email", "password", "displayName"), error.details.orEmpty().map { it.field })
    }

    @Test
    fun `reporta todos los campos invalidos a la vez`() {
        val error = assertFailsWith<AppException.Validation> {
            valid.copy(email = "x", timezone = "Nope/Nowhere").validate()
        }
        assertEquals(listOf("email", "timezone"), error.details.orEmpty().map { it.field })
    }

    @Test
    fun `el error es 400 VALIDATION_ERROR`() {
        val error = assertFailsWith<AppException.Validation> { RegisterRequest().validate() }
        assertEquals(400, error.status)
        assertEquals("VALIDATION_ERROR", error.code)
    }
}