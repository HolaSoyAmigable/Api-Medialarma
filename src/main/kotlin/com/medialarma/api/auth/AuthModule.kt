package com.medialarma.api.auth

import com.medialarma.api.config.AppConfig
import org.koin.dsl.module

val authModule = module {
    single<PasswordHasher> { BcryptPasswordHasher() }
    single { TokenService(get<AppConfig>().jwt, get()) }
    single<RefreshTokenRepository> { ExposedRefreshTokenRepository(get()) }
    single { AuthService(get(), get(), get(), get(), get()) }
}