package com.medialarma.api.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import com.medialarma.api.common.nowUtc
import com.medialarma.api.config.JwtConfig
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.util.Base64
import java.util.HexFormat
import java.util.UUID

data class AccessToken(val value: String, val expiresInSeconds: Int) {
    override fun toString() = "AccessToken(expiresInSeconds=$expiresInSeconds)"
}

/** Refresh token recién generado: [raw] se entrega al cliente una sola vez; solo [hash] se guarda. */
data class NewRefreshToken(val raw: String, val hash: String) {
    override fun toString() = "NewRefreshToken()"
}

class TokenService(
    private val jwtConfig: JwtConfig,
    private val clock: Clock,
    private val random: SecureRandom = SecureRandom(),
) {
    private val algorithm = Algorithm.HMAC256(jwtConfig.secret)

    /** Verifica firma, emisor, audiencia y expiración. Lo usa el plugin de autenticación de Ktor. */
    val verifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(jwtConfig.issuer)
        .withAudience(jwtConfig.audience)
        .build()

    /** JWT HS256 con sub, iss, aud, iat y exp, de 15 minutos de vigencia. */
    fun issueAccessToken(userId: UUID): AccessToken {
        val now = clock.nowUtc()
        val token = JWT.create()
            .withIssuer(jwtConfig.issuer)
            .withAudience(jwtConfig.audience)
            .withSubject(userId.toString())
            .withIssuedAt(now)
            .withExpiresAt(now.plus(ACCESS_TOKEN_TTL))
            .sign(algorithm)
        return AccessToken(token, ACCESS_TOKEN_TTL.seconds.toInt())
    }

    /** 256 bits aleatorios de SecureRandom, en Base64 URL-safe (43 caracteres). */
    fun newRefreshToken(): NewRefreshToken {
        val bytes = ByteArray(32).also { random.nextBytes(it) }
        val raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return NewRefreshToken(raw, hashRefreshToken(raw))
    }

    /** SHA-256 en hexadecimal (64 caracteres, como la columna CHAR(64)). */
    fun hashRefreshToken(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return HexFormat.of().formatHex(digest)
    }

    companion object {
        val ACCESS_TOKEN_TTL: Duration = Duration.ofMinutes(15)
        val REFRESH_TOKEN_TTL: Duration = Duration.ofDays(30)
    }
}