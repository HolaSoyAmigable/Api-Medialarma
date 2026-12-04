package com.medialarma.api.plugins

import com.medialarma.api.auth.AuthService
import com.medialarma.api.auth.authRoutes
import com.medialarma.api.care.CareService
import com.medialarma.api.care.caregiverRoutes
import com.medialarma.api.care.linkRoutes
import com.medialarma.api.contact.ContactService
import com.medialarma.api.contact.contactRoutes
import com.medialarma.api.devices.DeviceService
import com.medialarma.api.devices.deviceRoutes
import com.medialarma.api.medications.MedicationPhotoService
import com.medialarma.api.medications.medicationPhotoRoutes
import com.medialarma.api.health.HealthService
import com.medialarma.api.health.healthRoutes
import com.medialarma.api.intakes.IntakeService
import com.medialarma.api.intakes.intakeRoutes
import com.medialarma.api.medications.MedicationService
import com.medialarma.api.medications.medicationRoutes
import com.medialarma.api.schedules.ScheduleService
import com.medialarma.api.schedules.scheduleRoutes
import com.medialarma.api.stats.StatsService
import com.medialarma.api.stats.statsRoutes
import com.medialarma.api.users.UserService
import com.medialarma.api.users.userRoutes
import io.ktor.server.application.Application
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import org.koin.ktor.ext.inject

fun Application.configureRouting() {
    val healthService by inject<HealthService>()
    val authService by inject<AuthService>()
    val userService by inject<UserService>()
    val medicationService by inject<MedicationService>()
    val scheduleService by inject<ScheduleService>()
    val intakeService by inject<IntakeService>()
    val statsService by inject<StatsService>()
    val photoService by inject<MedicationPhotoService>()
    val careService by inject<CareService>()
    val deviceService by inject<DeviceService>()
    val contactService by inject<ContactService>()

    routing {
        docsRoutes()
        route("/api/v1") {
            healthRoutes(healthService)

            rateLimit(AuthRateLimit) {
                authRoutes(authService)
            }

            rateLimit(ContactRateLimit) {
                contactRoutes(contactService)
            }

            authenticate(JWT_AUTH) {
                rateLimit(ApiRateLimit) {
                    userRoutes(userService)
                    medicationRoutes(medicationService)
                    scheduleRoutes(scheduleService)
                    intakeRoutes(intakeService)
                    statsRoutes(statsService)
                    medicationPhotoRoutes(photoService)
                    linkRoutes(careService)
                    caregiverRoutes(careService)
                    deviceRoutes(deviceService)
                }
            }
        }
    }
}