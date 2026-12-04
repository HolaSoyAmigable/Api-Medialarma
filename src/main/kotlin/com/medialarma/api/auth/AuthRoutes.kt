package com.medialarma.api.auth

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/** Solo HTTP: leer el cuerpo, validar, delegar en el servicio y elegir el código de estado. */
fun Route.authRoutes(authService: AuthService) {
    route("/auth") {
        post("/register") {
            val request = call.receive<RegisterRequest>()
            request.validate()
            val result = authService.register(
                request.email, request.password, request.displayName, request.timezone, request.roleOrDefault(),
            )
            call.respond(HttpStatusCode.Created, result.toResponse())
        }

        post("/login") {
            val request = call.receive<LoginRequest>()
            call.respond(authService.login(request.email, request.password).toResponse())
        }

        post("/refresh") {
            val request = call.receive<RefreshRequest>()
            call.respond(authService.refresh(request.refreshToken).toTokensResponse())
        }

        post("/logout") {
            val request = call.receive<RefreshRequest>()
            authService.logout(request.refreshToken)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}