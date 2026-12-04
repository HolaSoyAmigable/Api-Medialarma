package com.medialarma.api.intakes

import org.koin.dsl.module

val intakesModule = module {
    single<IntakeRepository> { ExposedIntakeRepository(get()) }
    // Recibe IntakeRepository, MedicationRepository y ScheduleRepository (para validar referencias), el reloj y
    // DoseAlerts (avisos push a los cuidadores, definido en pushModule).
    single { IntakeService(get(), get(), get(), get(), get()) }
}
