package com.medialarma.api.users

import java.time.Instant
import java.util.UUID

/** Usuario junto con su hash de contraseña. Solo se usa al iniciar sesión. */
data class UserCredentials(val user: User, val passwordHash: String) {
    override fun toString() = "UserCredentials(userId=${user.id})"
}

interface UserRepository {
    /** Devuelve false si ya existe una cuenta con ese correo (sin distinguir mayúsculas). */
    suspend fun create(user: User, passwordHash: String): Boolean

    suspend fun findById(id: UUID): User?

    suspend fun findCredentialsByEmail(email: String): UserCredentials?

    /** Devuelve el usuario actualizado, o null si no existe. */
    /** [phone] null borra el teléfono (PUT reemplaza los campos modificables). */
    suspend fun updateProfile(id: UUID, displayName: String, timezone: String, updatedAt: Instant, phone: String? = null): User?

    /** Borrado físico; la base elimina en cascada todos sus datos y tokens. Devuelve false si no existía. */
    suspend fun delete(id: UUID): Boolean
}