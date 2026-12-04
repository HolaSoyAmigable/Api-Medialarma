package com.medialarma.api.intakes

import com.medialarma.api.auth.userId
import com.medialarma.api.common.SyncQueryParser
import com.medialarma.api.common.pathId
import com.medialarma.api.common.toResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

private const val RESOURCE = "Toma"

/** Solo HTTP: leer parámetros y cuerpo, validar, delegar en el servicio y elegir el código de estado. */
fun Route.intakeRoutes(service: IntakeService) {
    route("/intakes") {
        get {
            val filter = IntakeFilterParser.parse { name -> call.request.queryParameters[name] }
            val query = SyncQueryParser.parse { name -> call.request.queryParameters[name] }
            val page = service.list(call.userId(), query, filter)
            call.respond(page.toResponse { it.toResponse() })
        }

        post {
            val newIntake = call.receive<IntakeRequest>().validateForCreate()
            val result = service.create(call.userId(), newIntake)
            // 201 si se creó; 200 si el id ya existía y se devuelve lo guardado (POST idempotente).
            val status = if (result.created) HttpStatusCode.Created else HttpStatusCode.OK
            call.respond(status, result.intake.toResponse())
        }

        route("/{id}") {
            get {
                call.respond(service.get(call.userId(), call.pathId(RESOURCE)).toResponse())
            }

            put {
                val id = call.pathId(RESOURCE)
                val update = call.receive<IntakeRequest>().validateForUpdate(id)
                call.respond(service.update(call.userId(), id, update).toResponse())
            }

            delete {
                service.delete(call.userId(), call.pathId(RESOURCE))
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
