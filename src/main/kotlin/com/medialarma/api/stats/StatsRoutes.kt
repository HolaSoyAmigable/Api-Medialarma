package com.medialarma.api.stats

import com.medialarma.api.auth.userId
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route

/** Solo HTTP: leer parámetros, delegar en el servicio y responder. */
fun Route.statsRoutes(service: StatsService) {
    route("/stats") {
        get("/adherence") {
            val range = AdherenceRangeParser.parse { name -> call.request.queryParameters[name] }
            call.respond(service.adherence(call.userId(), range).toResponse())
        }
    }
}
