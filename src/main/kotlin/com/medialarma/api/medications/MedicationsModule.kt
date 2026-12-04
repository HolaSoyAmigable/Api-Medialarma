package com.medialarma.api.medications

import org.koin.dsl.module

val medicationsModule = module {
    single<MedicationRepository> { ExposedMedicationRepository(get()) }
    single { MedicationService(get(), get()) }
    single<MedicationPhotoRepository> { ExposedMedicationPhotoRepository(get()) }
    single { MedicationPhotoService(get(), get()) }
}
