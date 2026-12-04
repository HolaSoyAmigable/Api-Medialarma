package com.medialarma.api.health

import org.slf4j.LoggerFactory
import kotlin.coroutines.cancellation.CancellationException

class HealthService(private val repository: HealthRepository) {
    private val log = LoggerFactory.getLogger(HealthService::class.java)

    suspend fun isDatabaseUp(): Boolean =
        try {
            repository.ping()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("La base de datos no responde: ${e::class.simpleName}: ${e.message}")
            false
        }
}