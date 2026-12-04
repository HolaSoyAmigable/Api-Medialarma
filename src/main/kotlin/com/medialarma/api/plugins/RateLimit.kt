package com.medialarma.api.plugins

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

val AuthRateLimit = RateLimitName("auth")
val ApiRateLimit = RateLimitName("api")
val ContactRateLimit = RateLimitName("contact")

fun Application.configureRateLimit() {
    install(RateLimit) {
        // /auth/*: 10 peticiones por minuto por IP.
        register(AuthRateLimit) {
            rateLimiter(limit = 10, refillPeriod = 60.seconds)
            requestKey { call -> call.request.origin.remoteAddress }
        }
        // POST /contact es público: 5 mensajes cada 10 minutos por IP, para que no se use para spam.
        register(ContactRateLimit) {
            rateLimiter(limit = 5, refillPeriod = 10.minutes)
            requestKey { call -> call.request.origin.remoteAddress }
        }
        // Resto de la API: 120 por minuto por usuario (el id sale del token ya verificado).
        register(ApiRateLimit) {
            rateLimiter(limit = 120, refillPeriod = 60.seconds)
            requestKey { call -> call.principal<JWTPrincipal>()?.subject ?: call.request.origin.remoteAddress }
        }
    }
}