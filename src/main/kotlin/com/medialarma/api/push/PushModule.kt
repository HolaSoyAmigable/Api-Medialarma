package com.medialarma.api.push

import com.medialarma.api.intakes.DoseAlerts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.dsl.module
import org.slf4j.LoggerFactory

/**
 * FIREBASE_CREDENTIALS = ruta al JSON de la cuenta de servicio de Firebase (opcional).
 * Sin ella, o si el archivo no sirve, la API arranca igual y los avisos solo se anotan en el log.
 */
val pushModule = module {
    single<PushSender> { createPushSender(System.getenv("FIREBASE_CREDENTIALS")) }
    single<DoseAlerts> {
        DoseAlertNotifier(get(), get(), get(), get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }
}

private fun createPushSender(credentialsPath: String?): PushSender {
    val log = LoggerFactory.getLogger("com.medialarma.api.push.PushModule")
    if (credentialsPath.isNullOrBlank()) {
        log.info("FIREBASE_CREDENTIALS no está definida: los avisos push solo se anotarán en el log")
        return LogOnlyPushSender()
    }
    return try {
        FirebasePushSender.fromCredentials(credentialsPath).also { log.info("Firebase Cloud Messaging listo") }
    } catch (e: Exception) {
        log.error("No se pudo leer FIREBASE_CREDENTIALS; los avisos push solo se anotarán en el log", e)
        LogOnlyPushSender()
    }
}
