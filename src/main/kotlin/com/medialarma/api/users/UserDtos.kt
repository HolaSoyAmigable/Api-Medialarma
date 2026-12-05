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
    /** null si no lo ha capturado. */
    val phone: String?,
)

@Serializable
data class UpdateProfileRequest(
    val displayName: String = "",
    val timezone: String = "",
    /** Opcional; null o vacío lo borra. */
    val phone: String? = null,
)

fun User.toResponse() = UserResponse(
    id = id.toString(),
    email = email,
    displayName = displayName,
    timezone = timezone,
    createdAt = createdAt.toString(),
    role = role.name,
    phone = phone,
)

fun UpdateProfileRequest.validate() = validateFields {
    field("displayName", UserRules.displayNameIssue(UserRules.normalizeDisplayName(displayName)))
    field("timezone", UserRules.timezoneIssue(timezone))
    field("phone", UserRules.phoneIssue(UserRules.normalizePhone(phone)))
}