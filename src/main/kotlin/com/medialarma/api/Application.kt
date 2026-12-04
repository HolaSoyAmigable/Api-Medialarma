package com.medialarma.api

import com.medialarma.api.config.DatabaseFactory
import com.medialarma.api.config.toAppConfig
import com.medialarma.api.plugins.configureCompression
import com.medialarma.api.plugins.configureForwardedHeaders
import com.medialarma.api.plugins.configureKoin
import com.medialarma.api.plugins.configureMonitoring
import com.medialarma.api.plugins.configureRateLimit
import com.medialarma.api.plugins.configureRouting
import com.medialarma.api.plugins.configureSecurity
import com.medialarma.api.plugins.configureSecurityHeaders
import com.medialarma.api.plugins.configureSerialization
import com.medialarma.api.plugins.configureStatusPages
import io.ktor.server.application.*

/**
 * Punto de entrada de la aplicación. Ktor lo localiza a través de application.yaml
 * (ktor.application.modules) y lo ejecuta al arrancar el servidor.
 */
fun Application.module() {
    val appConfig = environment.config.toAppConfig()

    val dataSource = DatabaseFactory.createDataSource(appConfig.database)
    monitor.subscribe(ApplicationStopped) { dataSource.close() }
    DatabaseFactory.migrate(dataSource)
    val database = DatabaseFactory.connect(dataSource)

    configureMonitoring()
    configureSecurityHeaders()
    configureForwardedHeaders()
    configureCompression()
    configureSerialization()
    configureStatusPages()
    configureKoin(appConfig, database)
    configureSecurity()
    configureRateLimit()
    configureRouting()
}
