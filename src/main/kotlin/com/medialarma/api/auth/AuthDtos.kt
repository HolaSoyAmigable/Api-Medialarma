package com.medialarma.api.auth

import com.medialarma.api.common.validateFields
import com.medialarma.api.users.Role
import com.medialarma.api.users.UserResponse
import com.medialarma.api.users.UserRules
import kotlinx.serialization.Serializable

// Los toString() ocultan contraseñas y tokens: un data class los imprimiría completos si alguien lo registrara.

@Serializable
data class RegisterRequest(
    val email: String = "",
    val password: String = "",
    val displayName: String = "",
    val timezone: String? = null,
    /** PATIENT (por defecto) o CAREGIVER. */
    val role: String? = null,
) {
    override fun toString() = "RegisterRequest(email=$email, role=$role)"
}

@Serializable
data class LoginRequest(
    val email: String = "",
    val password: String = "",
) {
    override fun toString() = "LoginRequest(email=$email)"
}

@Serializable
data class RefreshRequest(val refreshToken: String = "") {
    override fun toString() = "RefreshRequest()"
}

// Sin valores por defecto: con la configuración actual de JSON, un campo con valor por defecto no se envía.
@Serializable
data class TokensResponse(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String,
    val expiresIn: Int,
) {
    override fun toString() = "TokensResponse(expiresIn=$expiresIn)"
}

@Serializable
data class AuthResponse(
    val user: UserResponse,
    val tokens: TokensResponse,
)

fun RegisterRequest.validate() = validateFields {
    field("email", UserRules.emailIssue(UserRules.normalizeEmail(email)))
    field("password", UserRules.passwordIssue(password))
    field("displayName", UserRules.displayNameIssue(UserRules.normalizeDisplayName(displayName)))
    timezone?.let { field("timezone", UserRules.timezoneIssue(it)) }
    role?.let { field("role", if (Role.fromText(it) == null) "Debe ser PATIENT o CAREGIVER" else null) }
}

/** Rol pedido al registrarse; sin rol, la cuenta es de paciente (así se comportaban las versiones anteriores). */
fun RegisterRequest.roleOrDefault(): Role = role?.let { Role.fromText(it) } ?: Role.PATIENT