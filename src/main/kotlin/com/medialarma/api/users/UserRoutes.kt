package com.medialarma.api.users

import com.medialarma.api.auth.userId
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.userRoutes(userService: UserService) {
    route("/users/me") {
        get {
            call.respond(userService.getProfile(call.userId()).toResponse())
        }

        put {
            val request = call.receive<UpdateProfileRequest>()
            request.validate()
            call.respond(userService.updateProfile(call.userId(), request.displayName, request.timezone, request.phone).toResponse())
        }

        delete {
            userService.deleteAccount(call.userId())
            call.respond(HttpStatusCode.NoContent)
        }
    }
}