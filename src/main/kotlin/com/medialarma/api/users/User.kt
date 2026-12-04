package com.medialarma.api.users

import java.time.Instant
import java.util.UUID

data class User(
    val id: UUID,
    val email: String,
    val displayName: String,
    val timezone: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)