package com.medialarma.api.care

import com.medialarma.api.auth.userId
import com.medialarma.api.common.pathId
import com.medialarma.api.stats.AdherenceRangeParser
import com.medialarma.api.stats.toResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

private const val CAREGIVER = "Cuidador"
private const val PATIENT = "Paciente"

/** Lado del paciente: su código para vincular y la lista de quienes lo acompañan. */
fun Route.linkRoutes(service: CareService) {
    route("/links") {
        post("/code") {
            call.respond(HttpStatusCode.Created, service.createCode(call.userId()).toResponse())
        }
        get("/caregivers") {
            call.respond(service.caregivers(call.userId()).map { it.toResponse() })
        }
        delete("/caregivers/{id}") {
            service.removeCaregiver(call.userId(), call.pathId(CAREGIVER))
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

/** Lado del cuidador: vincular pacientes y consultar su cumplimiento y sus tomas (solo lectura). */
fun Route.caregiverRoutes(service: CareService) {
    route("/caregiver/patients") {
        get {
            call.respond(service.patients(call.userId()).map { it.toResponse() })
        }
        post {
            val request = call.receive<LinkPatientRequest>()
            call.respond(HttpStatusCode.Created, service.linkPatient(call.userId(), request.code).toResponse())
        }
        route("/{id}") {
            delete {
                service.removePatient(call.userId(), call.pathId(PATIENT))
                call.respond(HttpStatusCode.NoContent)
            }
            get("/adherence") {
                val patientId = call.pathId(PATIENT)
                val range = AdherenceRangeParser.parse { name -> call.request.queryParameters[name] }
                call.respond(service.patientAdherence(call.userId(), patientId, range).toResponse())
            }
            get("/intakes") {
                val patientId = call.pathId(PATIENT)
                val range = AdherenceRangeParser.parse { name -> call.request.queryParameters[name] }
                call.respond(service.patientIntakes(call.userId(), patientId, range).map { it.toResponse() })
            }
        }
    }
}
