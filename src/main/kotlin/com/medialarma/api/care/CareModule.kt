package com.medialarma.api.care

import org.koin.dsl.module

val careModule = module {
    single<CareRepository> { ExposedCareRepository(get()) }
    single { CareService(get(), get(), get(), get()) }
}
