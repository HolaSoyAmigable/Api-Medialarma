package com.medialarma.api.health

interface HealthRepository {
    /** Lanza una excepción si la base de datos no responde. */
    suspend fun ping()
}