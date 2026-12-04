package com.medialarma.api.auth

import com.medialarma.api.FakePasswordHasher
import com.medialarma.api.FakeRefreshTokenRepository
import com.medialarma.api.FakeUserRepository
import com.medialarma.api.MutableClock
import com.medialarma.api.common.AppException
import com.medialarma.api.config.JwtConfig
import com.medialarma.api.suspendTest
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthServiceTest {

    private val clock = MutableClock(Instant.parse("2026-10-30T15:00:00Z"))
    private val users = FakeUserRepository()
    private val refreshTokens = FakeRefreshTokenRepository()
    private val hasher = FakePasswordHasher()
    private val tokenService = TokenService(
        JwtConfig(secret = "test-secret-test-secret-test-secret-123", issuer = "test-issuer", audience = "test-audience"),
        clock,
    )
    private val service = AuthService(users, refreshTokens, hasher, tokenService, clock)

    private suspend fun registerOscar() =
        service.register("  Oscar@Example.com ", "UnaClaveSegura123", "  Oscar ", null)

    // ---- registro ----

    @Test
    fun `registrar normaliza los datos, guarda solo hashes y abre sesion`() = suspendTest {
        val result = registerOscar()

        assertEquals("oscar@example.com", result.user.email)
        assertEquals("Oscar", result.user.displayName)
        assertEquals("America/Mexico_City", result.user.timezone)
        assertEquals(clock.instant(), result.user.createdAt)
        assertEquals(900, result.session.expiresIn)
        assertEquals("hashed:UnaClaveSegura123", users.findCredentialsByEmail("oscar@example.com")?.passwordHash)

        val stored = refreshTokens.tokens.single()
        assertEquals(tokenService.hashRefreshToken(result.session.refreshToken), stored.tokenHash)
        assertNotEquals(result.session.refreshToken, stored.tokenHash)
        assertEquals(clock.instant().plus(TokenService.REFRESH_TOKEN_TTL), stored.expiresAt)
    }

    @Test
    fun `registrar respeta la zona horaria enviada`() = suspendTest {
        val result = service.register("a@example.com", "UnaClaveSegura123", "Ana", "America/Monterrey")

        assertEquals("America/Monterrey", result.user.timezone)
    }

    @Test
    fun `registrar con un correo repetido, aunque cambien las mayusculas, da 409`() = suspendTest {
        registerOscar()

        val error = assertFailsWith<AppException.Conflict> {
            service.register("OSCAR@example.com", "OtraClave12345", "Otro", null)
        }

        assertEquals(409, error.status)
        assertEquals("EMAIL_ALREADY_EXISTS", error.code)
    }

    // ---- login ----

    @Test
    fun `login correcto devuelve al usuario y una sesion nueva`() = suspendTest {
        val registered = registerOscar()

        val result = service.login("OSCAR@example.com", "UnaClaveSegura123")

        assertEquals(registered.user, result.user)
        assertNotEquals(registered.session.refreshToken, result.session.refreshToken)
    }

    @Test
    fun `login con contrasena incorrecta o correo inexistente da el mismo error`() = suspendTest {
        registerOscar()

        val wrongPassword = assertFailsWith<AppException.Unauthorized> {
            service.login("oscar@example.com", "incorrecta123")
        }
        val unknownEmail = assertFailsWith<AppException.Unauthorized> {
            service.login("nadie@example.com", "lo-que-sea-123")
        }

        assertEquals(401, wrongPassword.status)
        assertEquals("INVALID_CREDENTIALS", wrongPassword.code)
        assertEquals(wrongPassword.code, unknownEmail.code)
        assertEquals(wrongPassword.message, unknownEmail.message)
    }

    @Test
    fun `login con correo inexistente tambien verifica una contrasena para igualar el tiempo`() = suspendTest {
        val before = hasher.verifyCalls

        assertFailsWith<AppException.Unauthorized> { service.login("nadie@example.com", "lo-que-sea-123") }

        assertEquals(before + 1, hasher.verifyCalls)
    }

    // ---- refresh ----

    @Test
    fun `refresh entrega tokens nuevos e invalida el anterior`() = suspendTest {
        val first = registerOscar().session

        val second = service.refresh(first.refreshToken)

        assertNotEquals(first.refreshToken, second.refreshToken)
        assertEquals(900, second.expiresIn)
        val oldToken = refreshTokens.findByHash(tokenService.hashRefreshToken(first.refreshToken))
        assertNotNull(oldToken?.revokedAt)
        assertNull(refreshTokens.findByHash(tokenService.hashRefreshToken(second.refreshToken))?.revokedAt)
    }

    @Test
    fun `refresh con un token desconocido da INVALID_REFRESH_TOKEN`() = suspendTest {
        val error = assertFailsWith<AppException.Unauthorized> { service.refresh("token-que-no-existe") }

        assertEquals(401, error.status)
        assertEquals("INVALID_REFRESH_TOKEN", error.code)
    }

    @Test
    fun `refresh con un token expirado da INVALID_REFRESH_TOKEN`() = suspendTest {
        val session = registerOscar().session
        clock.advance(Duration.ofDays(31))

        val error = assertFailsWith<AppException.Unauthorized> { service.refresh(session.refreshToken) }

        assertEquals("INVALID_REFRESH_TOKEN", error.code)
    }

    @Test
    fun `reutilizar un refresh token revoca todos los tokens del usuario`() = suspendTest {
        val first = registerOscar().session
        val second = service.refresh(first.refreshToken)

        // Alguien presenta de nuevo el token ya usado: se interpreta como posible robo.
        val reuse = assertFailsWith<AppException.Unauthorized> { service.refresh(first.refreshToken) }
        assertEquals("INVALID_REFRESH_TOKEN", reuse.code)

        // El token vigente también queda inservible.
        assertFailsWith<AppException.Unauthorized> { service.refresh(second.refreshToken) }
        assertTrue(refreshTokens.tokens.all { it.revokedAt != null })
    }

    // ---- logout ----

    @Test
    fun `logout revoca el refresh token y ya no sirve para renovar`() = suspendTest {
        val session = registerOscar().session

        service.logout(session.refreshToken)

        assertFailsWith<AppException.Unauthorized> { service.refresh(session.refreshToken) }
    }

    @Test
    fun `logout es idempotente y no falla con tokens desconocidos`() = suspendTest {
        val session = registerOscar().session

        service.logout("token-que-no-existe")
        service.logout(session.refreshToken)
        service.logout(session.refreshToken)
    }
}