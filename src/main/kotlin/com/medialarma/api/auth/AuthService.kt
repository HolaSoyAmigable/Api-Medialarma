package com.medialarma.api.auth

import com.medialarma.api.common.AppException
import com.medialarma.api.common.hasNulChar
import com.medialarma.api.common.nowUtc
import com.medialarma.api.users.User
import com.medialarma.api.users.Role
import com.medialarma.api.users.UserRepository
import com.medialarma.api.users.UserRules
import java.time.Clock
import java.util.UUID

/** Credenciales de una sesión recién abierta o renovada. */
data class Session(val accessToken: String, val refreshToken: String, val expiresIn: Int) {
    override fun toString() = "Session(expiresIn=$expiresIn)"
}

data class AuthResult(val user: User, val session: Session)

class AuthService(
    private val users: UserRepository,
    private val refreshTokens: RefreshTokenRepository,
    private val passwordHasher: PasswordHasher,
    private val tokenService: TokenService,
    private val clock: Clock,
) {
    // Hash falso para igualar el tiempo de login cuando el correo no existe. Se calcula la primera vez que
    // hace falta; si dos peticiones lo calculan a la vez no pasa nada (ambos hashes sirven igual).
    @Volatile
    private var dummyHash: String? = null

    /** Los datos ya deben haber pasado RegisterRequest.validate(). */
    suspend fun register(
        email: String,
        password: String,
        displayName: String,
        timezone: String?,
        role: Role = Role.PATIENT,
    ): AuthResult {
        val now = clock.nowUtc()
        val user = User(
            id = UUID.randomUUID(),
            email = UserRules.normalizeEmail(email),
            displayName = UserRules.normalizeDisplayName(displayName),
            timezone = timezone ?: UserRules.DEFAULT_TIMEZONE,
            createdAt = now,
            updatedAt = now,
            role = role,
        )
        if (!users.create(user, passwordHasher.hash(password))) {
            throw AppException.Conflict("EMAIL_ALREADY_EXISTS", "Ya existe una cuenta con ese correo")
        }
        return AuthResult(user, openSession(user.id))
    }

    suspend fun login(email: String, password: String): AuthResult {
        val normalizedEmail = UserRules.normalizeEmail(email)
        // PostgreSQL no admite U+0000 en texto: buscarlo lanzaría una excepción (500). Un correo así nunca pudo
        // registrarse (la validación lo rechaza), luego no existe; se sigue el mismo camino que "correo inexistente".
        val credentials = if (normalizedEmail.hasNulChar()) null else users.findCredentialsByEmail(normalizedEmail)
        val verified = if (credentials != null) {
            passwordHasher.verify(password, credentials.passwordHash)
        } else {
            passwordHasher.verify(password, dummyHash())
            false
        }
        if (credentials == null || !verified) throw invalidCredentials()
        return AuthResult(credentials.user, openSession(credentials.user.id))
    }

    /**
     * Rotación: cada refresh token sirve una sola vez. Si llega uno que ya estaba revocado se asume robo
     * y se revocan todos los tokens del usuario.
     */
    suspend fun refresh(refreshToken: String): Session {
        val stored = refreshTokens.findByHash(tokenService.hashRefreshToken(refreshToken))
            ?: throw invalidRefreshToken()
        val now = clock.nowUtc()

        if (stored.revokedAt != null) {
            refreshTokens.revokeAllForUser(stored.userId, now)
            throw invalidRefreshToken()
        }
        if (!stored.expiresAt.isAfter(now)) throw invalidRefreshToken()
        if (!refreshTokens.revoke(stored.id, now)) {
            // Otra petición lo usó justo antes que esta: también cuenta como reutilización.
            refreshTokens.revokeAllForUser(stored.userId, now)
            throw invalidRefreshToken()
        }
        return openSession(stored.userId)
    }

    /** Idempotente: si el token no existe o ya estaba revocado, no hace nada y no falla. */
    suspend fun logout(refreshToken: String) {
        val stored = refreshTokens.findByHash(tokenService.hashRefreshToken(refreshToken)) ?: return
        refreshTokens.revoke(stored.id, clock.nowUtc())
    }

    private suspend fun openSession(userId: UUID): Session {
        val access = tokenService.issueAccessToken(userId)
        val refresh = tokenService.newRefreshToken()
        val now = clock.nowUtc()
        refreshTokens.insert(
            RefreshToken(
                id = UUID.randomUUID(),
                userId = userId,
                tokenHash = refresh.hash,
                expiresAt = now.plus(TokenService.REFRESH_TOKEN_TTL),
                revokedAt = null,
                createdAt = now,
            ),
        )
        return Session(access.value, refresh.raw, access.expiresInSeconds)
    }

    private suspend fun dummyHash(): String =
        dummyHash ?: passwordHasher.hash(UUID.randomUUID().toString()).also { dummyHash = it }

    private fun invalidCredentials() =
        AppException.Unauthorized("INVALID_CREDENTIALS", "Correo o contraseña incorrectos")

    private fun invalidRefreshToken() =
        AppException.Unauthorized("INVALID_REFRESH_TOKEN", "El refresh token no es válido")
}
