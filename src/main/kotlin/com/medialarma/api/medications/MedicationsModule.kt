package com.medialarma.api.medications

import org.koin.dsl.module

val medicationsModule = module {
    single<MedicationRepository> { ExposedMedicationRepository(get()) }
    single { MedicationService(get(), get()) }
}
