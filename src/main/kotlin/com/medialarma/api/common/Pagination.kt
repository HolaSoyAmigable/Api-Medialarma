package com.medialarma.api.common

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Base64
import java.util.UUID

/** Posición de la última fila entregada: la pareja (updated_at, id) por la que se ordena todo. */
data class SyncCursor(val updatedAt: Instant, val id: UUID)

/** Parámetros comunes de las colecciones: limit, cursor, updatedSince e includeDeleted. */
data class SyncQuery(
    val limit: Int = SyncQueryParser.DEFAULT_LIMIT,
    val cursor: SyncCursor? = null,
    val updatedSince: Instant? = null,
    val includeDeleted: Boolean = false,
)

/** Página que devuelve un repositorio. [next] es null cuando no hay más páginas. */
data class Page<T>(val items: List<T>, val next: SyncCursor?)

/** Respuesta HTTP de una colección: {"items": [...], "nextCursor": "..." | null}. */
@Serializable
data class PageResponse<T>(val items: List<T>, val nextCursor: String?)

fun <T, R> Page<T>.toResponse(transform: (T) -> R): PageResponse<R> =
    PageResponse(items.map(transform), next?.let(CursorCodec::encode))

/**
 * Convierte el cursor en un texto opaco (Base64 URL-safe) y de vuelta.
 * El instante se guarda en microsegundos, que es la precisión de PostgreSQL.
 */
object CursorCodec {
    fun encode(cursor: SyncCursor): String {
        val micros = cursor.updatedAt.epochSecond * 1_000_000L + cursor.updatedAt.nano / 1_000
        val text = "$micros|${cursor.id}"
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
    }

    /** Devuelve null si el texto no es un cursor válido (o si su instante está fuera del rango admitido). */
    fun decode(raw: String): SyncCursor? = try {
        val text = String(Base64.getUrlDecoder().decode(raw), Charsets.UTF_8)
        val parts = text.split('|')
        if (parts.size != 2) {
            null
        } else {
            val micros = parts[0].toLong()
            val updatedAt = Instant.ofEpochSecond(
                Math.floorDiv(micros, 1_000_000L),
                Math.floorMod(micros, 1_000_000L) * 1_000L,
            )
            // Un cursor inventado con un instante absurdo llegaría a la base y daría un 500.
            if (updatedAt.isSupported()) SyncCursor(updatedAt, UUID.fromString(parts[1])) else null
        }
    } catch (e: IllegalArgumentException) {
        // Cubre Base64 inválido, número inválido y UUID inválido.
        null
    }
}

/** Lee los parámetros de paginación de la URL y valida todos a la vez. */
object SyncQueryParser {
    const val DEFAULT_LIMIT = 50
    const val MAX_LIMIT = 100

    /** [param] devuelve el valor de un parámetro de la URL, o null si no viene. */
    fun parse(param: (String) -> String?): SyncQuery {
        val issues = mutableListOf<FieldIssue>()
        var limit = DEFAULT_LIMIT
        var cursor: SyncCursor? = null
        var updatedSince: Instant? = null
        var includeDeleted = false

        val rawLimit = param("limit")
        if (rawLimit != null) {
            val value = rawLimit.toIntOrNull()
            if (value != null && value in 1..MAX_LIMIT) {
                limit = value
            } else {
                issues += FieldIssue("limit", "Debe ser un entero entre 1 y $MAX_LIMIT")
            }
        }

        val rawCursor = param("cursor")
        if (rawCursor != null) {
            cursor = CursorCodec.decode(rawCursor)
            if (cursor == null) {
                issues += FieldIssue("cursor", "El cursor no es válido")
            }
        }

        val rawSince = param("updatedSince")
        if (rawSince != null) {
            val parsed = try {
                Instant.parse(rawSince)
            } catch (e: DateTimeParseException) {
                null
            }
            if (parsed != null && parsed.isSupported()) {
                updatedSince = parsed
            } else {
                issues += FieldIssue("updatedSince", "Debe ser un instante ISO 8601 (por ejemplo 2026-10-30T15:04:05Z)")
            }
        }

        val rawDeleted = param("includeDeleted")
        if (rawDeleted != null) {
            when {
                rawDeleted.equals("true", ignoreCase = true) -> includeDeleted = true
                rawDeleted.equals("false", ignoreCase = true) -> includeDeleted = false
                else -> issues += FieldIssue("includeDeleted", "Debe ser true o false")
            }
        }

        if (issues.isNotEmpty()) throw AppException.Validation(issues)
        return SyncQuery(limit, cursor, updatedSince, includeDeleted)
    }
}
