package com.medialarma.api.schedules

import org.koin.dsl.module

val schedulesModule = module {
    single<ScheduleRepository> { ExposedScheduleRepository(get()) }
    // Recibe ScheduleRepository, MedicationRepository (para validar la referencia) y el reloj.
    single { ScheduleService(get(), get(), get()) }
}
