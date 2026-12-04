package com.medialarma.api.common

import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** Las columnas TIMESTAMPTZ de Exposed usan OffsetDateTime; el resto del código usa Instant. */
fun Instant.toUtcOffset(): OffsetDateTime = atOffset(ZoneOffset.UTC)

/** Instante actual según el reloj inyectado, truncado a milisegundos. */
fun Clock.nowUtc(): Instant = instant().truncatedTo(ChronoUnit.MILLIS)