package com.medialarma.api.health

import com.medialarma.api.common.dbQuery
import org.jetbrains.exposed.v1.jdbc.Database

class ExposedHealthRepository(private val database: Database) : HealthRepository {
    override suspend fun ping() {
        database.dbQuery { exec("SELECT 1") { it.next() } }
    }
}