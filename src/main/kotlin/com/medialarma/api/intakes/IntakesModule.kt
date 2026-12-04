package com.medialarma.api.intakes

import org.koin.dsl.module

val intakesModule = module {
    single<IntakeRepository> { ExposedIntakeRepository(get()) }
    // Recibe IntakeRepository, MedicationRepository y ScheduleRepository (para validar referencias) y el reloj.
    single { IntakeService(get(), get(), get(), get()) }
}
