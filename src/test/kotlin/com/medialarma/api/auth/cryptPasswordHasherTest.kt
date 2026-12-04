package com.medialarma.api.auth

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BcryptPasswordHasherTest {

    // Costo 4 (el mínimo): en pruebas no hace falta la lentitud de producción (12).
    private val hasher = BcryptPasswordHasher(cost = 4)

    @Test
    fun `verifica la contrasena correcta`() = runBlocking {
        val hash = hasher.hash("UnaClaveSegura123")
        assertTrue(hasher.verify("UnaClaveSegura123", hash))
    }

    @Test
    fun `rechaza una contrasena incorrecta`() = runBlocking {
        val hash = hasher.hash("UnaClaveSegura123")
        assertFalse(hasher.verify("otraClave12345", hash))
    }

    @Test
    fun `la misma contrasena produce hashes distintos y nunca queda en claro`() = runBlocking {
        val first = hasher.hash("UnaClaveSegura123")
        val second = hasher.hash("UnaClaveSegura123")
        assertNotEquals(first, second)
        assertFalse(first.contains("UnaClaveSegura123"))
    }

    @Test
    fun `una contrasena de mas de 72 bytes no coincide y no lanza excepcion`() = runBlocking {
        val hash = hasher.hash("UnaClaveSegura123")
        assertFalse(hasher.verify("a".repeat(73), hash))
    }
}