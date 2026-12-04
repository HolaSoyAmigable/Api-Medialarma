package com.medialarma.api.push

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.MulticastMessage
import com.google.firebase.messaging.Notification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.FileInputStream

/** Aviso para los teléfonos de los cuidadores. [data] viaja como extras: la app abre al paciente al tocarlo. */
data class PushMessage(val title: String, val body: String, val data: Map<String, String>)

interface PushSender {
    /** Devuelve los tokens que Firebase reporta como inexistentes (app desinstalada o sesión cerrada). */
    suspend fun send(tokens: List<String>, message: PushMessage): List<String>
}

/** Sin credenciales de Firebase la API funciona igual: el aviso solo se anota en el log. */
class LogOnlyPushSender : PushSender {
    private val log = LoggerFactory.getLogger(LogOnlyPushSender::class.java)

    override suspend fun send(tokens: List<String>, message: PushMessage): List<String> {
        log.info("Push no enviado (sin FIREBASE_CREDENTIALS): {} dispositivo(s), tipo={}", tokens.size, message.data["type"])
        return emptyList()
    }
}

/**
 * Envío real con Firebase Admin SDK. La cuenta de servicio (JSON) vive SOLO en el servidor: la ruta llega por la
 * variable FIREBASE_CREDENTIALS y nunca viaja en la app.
 */
class FirebasePushSender(private val messaging: FirebaseMessaging) : PushSender {
    private val log = LoggerFactory.getLogger(FirebasePushSender::class.java)

    override suspend fun send(tokens: List<String>, message: PushMessage): List<String> {
        if (tokens.isEmpty()) return emptyList()
        val invalid = mutableListOf<String>()
        // FCM acepta hasta 500 tokens por envío.
        for (chunk in tokens.chunked(MAX_TOKENS_PER_CALL)) {
            val multicast = MulticastMessage.builder()
                .addAllTokens(chunk)
                .setNotification(Notification.builder().setTitle(message.title).setBody(message.body).build())
                .putAllData(message.data)
                .setAndroidConfig(
                    AndroidConfig.builder()
                        .setPriority(AndroidConfig.Priority.HIGH)
                        // Mismo canal que crea la app (CaregiverAlertNotifier.CHANNEL_ID).
                        .setNotification(AndroidNotification.builder().setChannelId(ANDROID_CHANNEL_ID).build())
                        .build(),
                )
                .build()
            val response = withContext(Dispatchers.IO) { messaging.sendEachForMulticast(multicast) }
            response.responses.forEachIndexed { i, r ->
                val code = r.exception?.messagingErrorCode
                if (!r.isSuccessful && (code == MessagingErrorCode.UNREGISTERED || code == MessagingErrorCode.INVALID_ARGUMENT)) {
                    invalid += chunk[i]
                }
            }
            if (response.failureCount > 0) {
                log.warn("Push: {} de {} envíos fallaron", response.failureCount, chunk.size)
            }
        }
        return invalid
    }

    companion object {
        const val ANDROID_CHANNEL_ID = "caregiver_alerts"
        private const val MAX_TOKENS_PER_CALL = 500

        /** Lee la cuenta de servicio desde [credentialsPath] e inicializa una instancia propia de Firebase. */
        fun fromCredentials(credentialsPath: String): FirebasePushSender {
            val credentials = FileInputStream(credentialsPath).use { GoogleCredentials.fromStream(it) }
            val options = FirebaseOptions.builder().setCredentials(credentials).build()
            val app = FirebaseApp.getApps().firstOrNull { it.name == APP_NAME } ?: FirebaseApp.initializeApp(options, APP_NAME)
            return FirebasePushSender(FirebaseMessaging.getInstance(app))
        }

        private const val APP_NAME = "medialarma"
    }
}
