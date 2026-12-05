package com.medialarma.api.users

import com.medialarma.api.common.NUL_CHAR_ISSUE
import com.medialarma.api.common.hasNulChar
import java.time.ZoneId
import java.util.Locale

/** Reglas de los campos de usuario. Cada función de "issue" devuelve el problema, o null si es válido. */
object UserRules {
    const val DEFAULT_TIMEZONE = "America/Mexico_City"
    const val PASSWORD_MAX_BYTES = 72 // límite de BCrypt

    private const val EMAIL_MAX_LENGTH = 254
    private const val PASSWORD_MIN_BYTES = 8
    private const val DISPLAY_NAME_MAX_LENGTH = 60

    private val emailPattern = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    private val knownZones: Set<String> = ZoneId.getAvailableZoneIds()

    fun normalizeEmail(email: String): String = email.trim().lowercase(Locale.ROOT)

    fun normalizeDisplayName(name: String): String = name.trim()

    /** Recibe el correo ya normalizado. */
    fun emailIssue(email: String): String? = when {
        email.length > EMAIL_MAX_LENGTH -> "Debe tener máximo $EMAIL_MAX_LENGTH caracteres"
        email.hasNulChar() || !emailPattern.matches(email) -> "Formato de correo no válido"
        else -> null
    }

    fun passwordIssue(password: String): String? {
        val bytes = password.toByteArray(Charsets.UTF_8).size
        return if (bytes in PASSWORD_MIN_BYTES..PASSWORD_MAX_BYTES) {
            null
        } else {
            "Debe tener entre $PASSWORD_MIN_BYTES y $PASSWORD_MAX_BYTES bytes en UTF-8"
        }
    }

    /** Recibe el nombre ya normalizado (sin espacios en los extremos). */
    fun displayNameIssue(name: String): String? = when {
        name.hasNulChar() -> NUL_CHAR_ISSUE
        name.length in 1..DISPLAY_NAME_MAX_LENGTH -> null
        else -> "Debe tener entre 1 y $DISPLAY_NAME_MAX_LENGTH caracteres"
    }

    fun timezoneIssue(timezone: String): String? =
        if (timezone in knownZones) null else "Debe ser un identificador IANA válido, por ejemplo $DEFAULT_TIMEZONE"

    // ---- Teléfono (V3) ----

    private const val PHONE_MAX_LENGTH = 20
    private val PHONE_CHARS = Regex("""^\+?[0-9 ()-]+$""")

    /** Quita espacios en los extremos; vacío cuenta como "sin teléfono". */
    fun normalizePhone(phone: String?): String? = phone?.trim()?.ifEmpty { null }

    /** Dígitos, espacios, paréntesis, guiones y un + inicial; de 7 a 15 dígitos (formato internacional E.164). */
    fun phoneIssue(phone: String?): String? {
        if (phone == null) return null
        val digits = phone.count { it.isDigit() }
        return when {
            phone.length > PHONE_MAX_LENGTH -> "Debe tener máximo $PHONE_MAX_LENGTH caracteres"
            !PHONE_CHARS.matches(phone) || digits !in 7..15 -> "Escribe un teléfono válido, por ejemplo 961 123 4567"
            else -> null
        }
    }
}
