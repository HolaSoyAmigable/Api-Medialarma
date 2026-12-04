package com.medialarma.api.users

import com.medialarma.api.FakeUserRepository
import com.medialarma.api.MutableClock
import com.medialarma.api.common.AppException
import com.medialarma.api.suspendTest
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UserServiceTest {

    private val clock = MutableClock(Instant.parse("2026-10-30T15:00:00Z"))
    private val users = FakeUserRepository()
    private val service = UserService(users, clock)

    private suspend fun existingUser(): User {
        val user = User(UUID.randomUUID(), "oscar@example.com", "Oscar", "America/Mexico_City", clock.instant(), clock.instant())
        users.create(user, "hash")
        return user
    }

    @Test
    fun `consulta el perfil de un usuario existente`() = suspendTest {
        val user = existingUser()

        assertEquals(user, service.getProfile(user.id))
    }

    @Test
    fun `consultar un usuario inexistente da 404`() = suspendTest {
        val error = assertFailsWith<AppException.NotFound> { service.getProfile(UUID.randomUUID()) }

        assertEquals(404, error.status)
        assertEquals("NOT_FOUND", error.code)
    }

    @Test
    fun `actualiza nombre y zona horaria, recorta espacios y registra la hora`() = suspendTest {
        val user = existingUser()
        clock.advance(Duration.ofMinutes(5))

        val updated = service.updateProfile(user.id, "  Oscar G  ", "America/Monterrey")

        assertEquals("Oscar G", updated.displayName)
        assertEquals("America/Monterrey", updated.timezone)
        assertEquals(clock.instant(), updated.updatedAt)
        assertEquals(user.createdAt, updated.createdAt)
    }

    @Test
    fun `actualizar un usuario inexistente da 404`() = suspendTest {
        assertFailsWith<AppException.NotFound> {
            service.updateProfile(UUID.randomUUID(), "X", "America/Mexico_City")
        }
    }

    @Test
    fun `eliminar la cuenta es idempotente`() = suspendTest {
        val user = existingUser()

        service.deleteAccount(user.id)
        service.deleteAccount(user.id)

        assertFailsWith<AppException.NotFound> { service.getProfile(user.id) }
    }
}