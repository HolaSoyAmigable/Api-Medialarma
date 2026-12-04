package com.medialarma.api.schedules

import com.medialarma.api.auth.userId
import com.medialarma.api.common.AppException
import com.medialarma.api.common.FieldIssue
import com.medialarma.api.common.SyncQueryParser
import com.medialarma.api.common.pathId
import com.medialarma.api.common.toResponse
import com.medialarma.api.common.toUuidOrNull
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

private const val RESOURCE = "Horario"

/** Solo HTTP: leer parámetros y cuerpo, validar, delegar en el servicio y elegir el código de estado. */
fun Route.scheduleRoutes(service: ScheduleService) {
    route("/schedules") {
        get {
            val query = SyncQueryParser.parse { name -> call.request.queryParameters[name] }
            val medicationId = call.request.queryParameters["medicationId"]?.let(::parseMedicationFilter)
            val page = service.list(call.userId(), query, medicationId)
            call.respond(page.toResponse { it.toResponse() })
        }

        post {
            val newSchedule = call.receive<ScheduleRequest>().validateForCreate()
            val result = service.create(call.userId(), newSchedule)
            // 201 si se creó; 200 si el id ya existía y se devuelve lo guardado (POST idempotente).
            val status = if (result.created) HttpStatusCode.Created else HttpStatusCode.OK
            call.respond(status, result.schedule.toResponse())
        }

        route("/{id}") {
            get {
                call.respond(service.get(call.userId(), call.pathId(RESOURCE)).toResponse())
            }

            put {
                val id = call.pathId(RESOURCE)
                val update = call.receive<ScheduleRequest>().validateForUpdate(id)
                call.respond(service.update(call.userId(), id, update).toResponse())
            }

            delete {
                service.delete(call.userId(), call.pathId(RESOURCE))
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

private fun parseMedicationFilter(raw: String) =
    raw.toUuidOrNull()
        ?: throw AppException.Validation(listOf(FieldIssue("medicationId", "Debe ser un UUID válido")))
