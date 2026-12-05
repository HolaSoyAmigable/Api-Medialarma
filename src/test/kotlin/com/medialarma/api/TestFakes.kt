package com.medialarma.api

import com.medialarma.api.auth.PasswordHasher
import com.medialarma.api.auth.RefreshToken
import com.medialarma.api.auth.RefreshTokenRepository
import com.medialarma.api.users.User
import com.medialarma.api.users.UserCredentials
import com.medialarma.api.users.UserRepository
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** Ejecuta una prueba que llama funciones suspend y garantiza que la función de prueba devuelva Unit. */
fun suspendTest(block: suspend () -> Unit) = runBlocking { block() }

/** Reloj de pruebas: el tiempo solo avanza cuando la prueba lo pide. */
class MutableClock(private var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = now
    fun advance(duration: Duration) {
        now = now.plus(duration)
    }
}

/** Hash instantáneo y reversible: solo para pruebas. Cuenta las verificaciones para comprobar el tiempo parejo. */
class FakePasswordHasher : PasswordHasher {
    var verifyCalls = 0
        private set

    override suspend fun hash(password: String) = "hashed:$password"

    override suspend fun verify(password: String, hash: String): Boolean {
        verifyCalls++
        return hash == "hashed:$password"
    }
}

class FakeUserRepository : UserRepository {
    private val users = mutableMapOf<UUID, UserCredentials>()

    override suspend fun create(user: User, passwordHash: String): Boolean {
        if (users.values.any { it.user.email.equals(user.email, ignoreCase = true) }) return false
        users[user.id] = UserCredentials(user, passwordHash)
        return true
    }

    override suspend fun findById(id: UUID): User? = users[id]?.user

    override suspend fun findCredentialsByEmail(email: String): UserCredentials? =
        users.values.firstOrNull { it.user.email.equals(email, ignoreCase = true) }

    override suspend fun updateProfile(
        id: UUID,
        displayName: String,
        timezone: String,
        updatedAt: Instant,
        phone: String?,
    ): User? {
        val current = users[id] ?: return null
        val updated = current.user.copy(displayName = displayName, timezone = timezone, updatedAt = updatedAt, phone = phone)
        users[id] = current.copy(user = updated)
        return updated
    }

    override suspend fun delete(id: UUID): Boolean = users.remove(id) != null
}

class FakeRefreshTokenRepository : RefreshTokenRepository {
    /** Visible para que las pruebas puedan inspeccionar qué se guardó. */
    val tokens = mutableListOf<RefreshToken>()

    override suspend fun insert(token: RefreshToken) {
        tokens += token
    }

    override suspend fun findByHash(tokenHash: String): RefreshToken? = tokens.firstOrNull { it.tokenHash == tokenHash }

    override suspend fun revoke(id: UUID, at: Instant): Boolean {
        val index = tokens.indexOfFirst { it.id == id && it.revokedAt == null }
        if (index < 0) return false
        tokens[index] = tokens[index].copy(revokedAt = at)
        return true
    }

    override suspend fun revokeAllForUser(userId: UUID, at: Instant): Int {
        var count = 0
        tokens.indices.forEach { index ->
            val token = tokens[index]
            if (token.userId == userId && token.revokedAt == null) {
                tokens[index] = token.copy(revokedAt = at)
                count++
            }
        }
        return count
    }
}