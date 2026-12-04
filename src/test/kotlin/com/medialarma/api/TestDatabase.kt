package com.medialarma.api

import com.medialarma.api.config.DatabaseFactory
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.jdbc.Database

/** Crea una base vacía con las migraciones aplicadas, ejecuta la prueba y cierra el pool al terminar. */
fun withTestDatabase(block: suspend (Database) -> Unit) {
    DatabaseFactory.createDataSource(TestPostgres.newDatabaseConfig()).use { dataSource ->
        DatabaseFactory.migrate(dataSource)
        runBlocking { block(DatabaseFactory.connect(dataSource)) }
    }
}