package com.medialarma.api.users

import com.medialarma.api.common.AppException
import com.medialarma.api.common.nowUtc
import java.time.Clock
import java.util.UUID

class UserService(
    private val users: UserRepository,
    private val clock: Clock,
) {
    suspend fun getProfile(userId: UUID): User =
        users.findById(userId) ?: throw notFound()

    /** Los datos ya deben haber pasado UpdateProfileRequest.validate(). */
    suspend fun updateProfile(userId: UUID, displayName: String, timezone: String, phone: String? = null): User =
        users.updateProfile(
            id = userId,
            displayName = UserRules.normalizeDisplayName(displayName),
            timezone = timezone,
            updatedAt = clock.nowUtc(),
            phone = UserRules.normalizePhone(phone),
        ) ?: throw notFound()

    /** Idempotente: borrar una cuenta que ya no existe también termina bien. */
    suspend fun deleteAccount(userId: UUID) {
        users.delete(userId)
    }

    private fun notFound() = AppException.NotFound("Usuario")
}