package com.medialarma.api.common

import io.ktor.server.application.ApplicationCall
import java.util.UUID

/**
 * Lee el parámetro {id} de la ruta. Si no es un UUID canónico, el recurso no puede existir:
 * se responde 404 (igual que uno inexistente o ajeno) en lugar de 400.
 */
fun ApplicationCall.pathId(resource: String): UUID =
    parameters["id"]?.toUuidOrNull() ?: throw AppException.NotFound(resource)
