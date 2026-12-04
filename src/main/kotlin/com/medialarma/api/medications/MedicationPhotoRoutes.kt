package com.medialarma.api.medications

import com.medialarma.api.auth.userId
import com.medialarma.api.common.pathId
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray

private const val RESOURCE = "Medicamento"

/**
 * Foto del medicamento: el cuerpo es la imagen tal cual (image/jpeg o image/png), no JSON.
 * PUT devuelve el medicamento con su nuevo photoUpdatedAt; GET devuelve los bytes de la imagen.
 */
fun Route.medicationPhotoRoutes(service: MedicationPhotoService) {
    route("/medications/{id}/photo") {
        put {
            val id = call.pathId(RESOURCE)
            // Si el cliente declara el tamaño, se rechaza antes de leer nada.
            call.request.header(HttpHeaders.ContentLength)?.toLongOrNull()?.let {
                if (it > PhotoRules.MAX_BYTES) throw PhotoRules.tooLarge()
            }
            // Se lee como máximo un byte más del límite: suficiente para saber si lo supera sin cargar más.
            val bytes = call.receiveChannel().readRemaining(PhotoRules.MAX_BYTES + 1L).readByteArray()
            val medication = service.upload(call.userId(), id, call.request.header(HttpHeaders.ContentType), bytes)
            call.respond(medication.toResponse())
        }

        get {
            val photo = service.download(call.userId(), call.pathId(RESOURCE))
            // La foto es un dato de salud: que ningún intermediario la guarde en caché.
            call.response.header(HttpHeaders.CacheControl, "private, no-store")
            call.respondBytes(photo.bytes, ContentType.parse(photo.contentType))
        }
    }
}
