package com.medialarma.api.users

import com.medialarma.api.common.validateFields
import kotlinx.serialization.Serializable

@Serializable
data class UserResponse(
    val id: String,
    val email: String,
    val displayName: String,
    val timezone: String,
    val createdAt: String,
    /** PATIENT o CAREGIVER. */
    val role: String,
)

@Serializable
data class UpdateProfileRequest(
    val displayName: String = "",
    val timezone: String = "",
)

fun User.toResponse() = UserResponse(
    id = id.toString(),
    email = email,
    displayName = displayName,
    timezone = timezone,
    createdAt = createdAt.toString(),
    role = role.name,
)

fun UpdateProfileRequest.validate() = validateFields {
    field("displayName", UserRules.displayNameIssue(UserRules.normalizeDisplayName(displayName)))
    field("timezone", UserRules.timezoneIssue(timezone))
}