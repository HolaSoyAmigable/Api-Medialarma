package com.medialarma.api.auth

import java.time.Instant
import java.util.UUID

/** Fila de un refresh token. Solo se guarda el hash SHA-256 del token, nunca el token en claro. */
data class RefreshToken(
    val id: UUID,
    val userId: UUID,
    val tokenHash: String,
    val expiresAt: Instant,
    val revokedAt: Instant?,
    val createdAt: Instant,
) {
    override fun toString() = "RefreshToken(id=$id, userId=$userId)"
}

interface RefreshTokenRepository {
    suspend fun insert(token: RefreshToken)

    suspend fun findByHash(tokenHash: String): RefreshToken?

    /**
     * Revoca el token solo si seguía activo. Devuelve true si ESTA llamada lo revocó; false si ya estaba
     * revocado o no existe. Al ser una sola sentencia atómica, dos renovaciones simultáneas del mismo
     * token no pueden ganar las dos.
     */
    suspend fun revoke(id: UUID, at: Instant): Boolean

    /** Revoca todos los tokens activos del usuario y devuelve cuántos eran. */
    suspend fun revokeAllForUser(userId: UUID, at: Instant): Int
}