package com.medialarma.api.auth

import com.medialarma.api.common.AppException
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import java.util.UUID

fun JWTPrincipal.userIdOrNull(): UUID? =
    subject?.let { runCatching { UUID.fromString(it) }.getOrNull() }

/** Id del usuario autenticado. Solo se llama dentro de rutas protegidas por authenticate. */
fun ApplicationCall.userId(): UUID =
    principal<JWTPrincipal>()?.userIdOrNull()
        ?: throw AppException.Unauthorized("UNAUTHORIZED", "No autenticado")