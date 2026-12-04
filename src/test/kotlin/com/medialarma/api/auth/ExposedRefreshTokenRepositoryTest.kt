package com.medialarma.api.auth

import com.medialarma.api.users.ExposedUserRepository
import com.medialarma.api.users.User
import com.medialarma.api.withTestDatabase
import org.jetbrains.exposed.v1.jdbc.Database
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExposedRefreshTokenRepositoryTest {

    private val now = Instant.parse("2026-10-30T15:04:05Z")

    private suspend fun createUser(db: Database, email: String): UUID {
        val user = User(UUID.randomUUID(), email, "Oscar", "America/Mexico_City", now, now)
        ExposedUserRepository(db).create(user, "hash")
        return user.id
    }

    private fun token(userId: UUID, hashChar: Char) = RefreshToken(
        id = UUID.randomUUID(),
        userId = userId,
        tokenHash = hashChar.toString().repeat(64),
        expiresAt = now.plusSeconds(30L * 24 * 3600),
        revokedAt = null,
        createdAt = now,
    )

    @Test
    fun `guarda un token y lo encuentra por su hash`() = withTestDatabase { db ->
        val repository = ExposedRefreshTokenRepository(db)
        val token = token(createUser(db, "oscar@example.com"), 'a')

        repository.insert(token)

        assertEquals(token, repository.findByHash(token.tokenHash))
    }

    @Test
    fun `findByHash devuelve null si no existe`() = withTestDatabase { db ->
        assertNull(ExposedRefreshTokenRepository(db).findByHash("z".repeat(64)))
    }

    @Test
    fun `revoke funciona una sola vez`() = withTestDatabase { db ->
        val repository = ExposedRefreshTokenRepository(db)
        val token = token(createUser(db, "oscar@example.com"), 'a')
        repository.insert(token)
        val revokedAt = now.plusSeconds(10)

        assertTrue(repository.revoke(token.id, revokedAt))
        assertFalse(repository.revoke(token.id, revokedAt.plusSeconds(5)))

        // La segunda llamada no debe sobrescribir la fecha de la primera revocación.
        assertEquals(revokedAt, repository.findByHash(token.tokenHash)?.revokedAt)
    }

    @Test
    fun `revoke de un token inexistente devuelve false`() = withTestDatabase { db ->
        assertFalse(ExposedRefreshTokenRepository(db).revoke(UUID.randomUUID(), now))
    }

    @Test
    fun `revokeAllForUser revoca solo los tokens activos de ese usuario`() = withTestDatabase { db ->
        val repository = ExposedRefreshTokenRepository(db)
        val owner = createUser(db, "oscar@example.com")
        val other = createUser(db, "otro@example.com")
        val active1 = token(owner, 'a')
        val active2 = token(owner, 'b')
        val alreadyRevoked = token(owner, 'c')
        val foreign = token(other, 'd')
        listOf(active1, active2, alreadyRevoked, foreign).forEach { repository.insert(it) }
        repository.revoke(alreadyRevoked.id, now.plusSeconds(1))

        val revoked = repository.revokeAllForUser(owner, now.plusSeconds(60))

        assertEquals(2, revoked)
        assertNotNull(repository.findByHash(active1.tokenHash)?.revokedAt)
        assertNotNull(repository.findByHash(active2.tokenHash)?.revokedAt)
        assertNull(repository.findByHash(foreign.tokenHash)?.revokedAt)
        assertEquals(now.plusSeconds(1), repository.findByHash(alreadyRevoked.tokenHash)?.revokedAt)
    }
}