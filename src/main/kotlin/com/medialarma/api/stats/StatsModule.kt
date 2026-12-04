package com.medialarma.api.stats

import org.koin.dsl.module

val statsModule = module {
    single<StatsRepository> { ExposedStatsRepository(get()) }
    single { StatsService(get()) }
}
