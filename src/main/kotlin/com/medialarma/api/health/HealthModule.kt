package com.medialarma.api.health

import org.koin.dsl.module

val healthModule = module {
    single<HealthRepository> { ExposedHealthRepository(get()) }
    single { HealthService(get()) }
}