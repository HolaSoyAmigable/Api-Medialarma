package com.medialarma.api.users

import org.koin.dsl.module

val usersModule = module {
    single<UserRepository> { ExposedUserRepository(get()) }
    single { UserService(get(), get()) }
}