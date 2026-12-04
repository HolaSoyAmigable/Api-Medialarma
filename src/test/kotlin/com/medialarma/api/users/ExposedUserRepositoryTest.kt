package com.medialarma.api.users

import com.medialarma.api.auth.ExposedRefreshTokenRepository
import com.medialarma.api.auth.RefreshToken
import com.medialarma.api.withTestDatabase
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExposedUserRepositoryTest {

    private val createdAt = Instant.parse("2026-10-30T15:04:05Z")

    private fun newUser(email: String = "oscar@example.com") = User(
        id = UUID.randomUUID(),
        email = email,
        displayName = "Oscar",
        timezone = "America/Mexico_City",
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    @Test
    fun `crea un usuario y lo encuentra por id`() = withTestDatabase { db ->
        val repository = ExposedUserRepository(db)
        val user = newUser()

        assertTrue(repository.create(user, "hash"))

        assertEquals(user, repository.findById(user.id))
    }

    @Test
    fun `findById devuelve null si no existe`() = withTestDatabase { db ->
        assertNull(ExposedUserRepository(db).findById(UUID.randomUUID()))
    }

    @Test
    fun `busca credenciales por correo sin distinguir mayusculas`() = withTestDatabase { db ->
        val repository = ExposedUserRepository(db)
        val user = newUser()
        repository.create(user, "hash-secreto")

        val credentials = repository.findCredentialsByEmail("OSCAR@Example.com")

        assertNotNull(credentials)
        assertEquals(user, credentials.user)
        assertEquals("hash-secreto", credentials.passwordHash)
        assertNull(repository.findCredentialsByEmail("otro@example.com"))
    }

    @Test
    fun `rechaza un correo repetido aunque cambien las mayusculas`() = withTestDatabase { db ->
        val repository = ExposedUserRepository(db)

        assertTrue(repository.create(newUser("Oscar@Example.com"), "hash-1"))
        assertFalse(repository.create(newUser("oscar@example.com"), "hash-2"))

        assertEquals("hash-1", repository.findCredentialsByEmail("oscar@example.com")?.passwordHash)
    }

    @Test
    fun `actualiza nombre y zona horaria sin tocar lo demas`() = withTestDatabase { db ->
        val repository = ExposedUserRepository(db)
        val user = newUser()
        repository.create(user, "hash")
        val later = createdAt.plusSeconds(60)

        val updated = repository.updateProfile(user.id, "Oscar G", "America/Monterrey", later)

        assertNotNull(updated)
        assertEquals("Oscar G", updated.displayName)
        assertEquals("America/Monterrey", updated.timezone)
        assertEquals(later, updated.updatedAt)
        assertEquals(createdAt, updated.createdAt)
        assertEquals(user.email, updated.email)
    }

    @Test
    fun `actualizar un usuario inexistente devuelve null`() = withTestDatabase { db ->
        val result = ExposedUserRepository(db).updateProfile(UUID.randomUUID(), "X", "America/Mexico_City", createdAt)
        assertNull(result)
    }

    @Test
    fun `eliminar borra al usuario y sus refresh tokens en cascada`() = withTestDatabase { db ->
        val repository = ExposedUserRepository(db)
        val tokens = ExposedRefreshTokenRepository(db)
        val user = newUser()
        repository.create(user, "hash")
        val tokenHash = "a".repeat(64)
        tokens.insert(RefreshToken(UUID.randomUUID(), user.id, tokenHash, createdAt.plusSeconds(3600), null, createdAt))

        assertTrue(repository.delete(user.id))

        assertNull(repository.findById(user.id))
        assertNull(tokens.findByHash(tokenHash))
        assertFalse(repository.delete(user.id))
    }
}