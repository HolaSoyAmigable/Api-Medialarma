package com.medialarma.api.common

import java.time.Instant
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/** Mensaje estándar para un instante mal escrito. */
const val INSTANT_FORMAT_ISSUE = "Debe ser un instante ISO 8601 (por ejemplo 2026-10-30T15:04:05Z)"

// Instant.parse acepta años de hasta nueve dígitos, pero PostgreSQL no: un instante así llegaría a la base
// y terminaría en un 500. Se admiten solo los años 1 a 9999, que sobran para un historial de tomas.
private val MIN_SUPPORTED: Instant = Instant.parse("0001-01-01T00:00:00Z")
private val MAX_SUPPORTED: Instant = Instant.parse("9999-12-31T23:59:59.999Z")

/** True si el instante cae dentro del rango que la API y la base de datos aceptan. */
fun Instant.isSupported(): Boolean = this >= MIN_SUPPORTED && this <= MAX_SUPPORTED

/**
 * Lee un instante ISO 8601 o devuelve null (también si está fuera de rango). Se trunca a milisegundos, igual
 * que las marcas del servidor (Clock.nowUtc), para que lo que se responde sea idéntico a lo que luego devuelve
 * la base.
 */
fun String.toInstantOrNull(): Instant? =
    try {
        Instant.parse(this).truncatedTo(ChronoUnit.MILLIS).takeIf { it.isSupported() }
    } catch (e: DateTimeParseException) {
        null
    }
