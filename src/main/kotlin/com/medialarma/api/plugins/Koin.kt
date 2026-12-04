package com.medialarma.api.plugins

import com.medialarma.api.auth.authModule
import com.medialarma.api.config.AppConfig
import com.medialarma.api.health.healthModule
import com.medialarma.api.intakes.intakesModule
import com.medialarma.api.medications.medicationsModule
import com.medialarma.api.schedules.schedulesModule
import com.medialarma.api.stats.statsModule
import com.medialarma.api.care.careModule
import com.medialarma.api.contact.contactModule
import com.medialarma.api.devices.devicesModule
import com.medialarma.api.push.pushModule
import com.medialarma.api.users.usersModule
import io.ktor.server.application.Application
import io.ktor.server.application.install
import org.jetbrains.exposed.v1.jdbc.Database
import org.koin.dsl.module
import org.koin.ktor.plugin.Koin
import java.time.Clock

fun Application.configureKoin(appConfig: AppConfig, database: Database) {
    install(Koin) {
        modules(
            module {
                single { appConfig }
                single { database }
                single<Clock> { Clock.systemUTC() }
            },
            healthModule,
            usersModule,
            authModule,
            medicationsModule,
            schedulesModule,
            intakesModule,
            statsModule,
            careModule,
            devicesModule,
            contactModule,
            pushModule,
        )
    }
}