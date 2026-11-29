
package com.ecosuma.notifications

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.Notification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.util.Base64

data class ResultadoNotificacion(
    val enviada: Boolean,
    val mensajeId: String? = null,
    val codigoError: String? = null,
    val tokenInvalido: Boolean = false,
    val reintentar: Boolean = false
)

object FirebaseService {

    private const val APP_NAME = "ecosuma-notifications"

    @Volatile
    private var firebaseApp: FirebaseApp? = null

    fun estaHabilitado(): Boolean {

        return System.getenv(
            "ECOSUMA_FIREBASE_ENABLED"
        ) == "true"
    }

    // Inicializar Firebase de forma segura
    @Synchronized
    fun inicializar(): Boolean {

        if (!estaHabilitado()) {

            return false
        }

        if (firebaseApp != null) {

            return true
        }

        val credencialesBase64 = System.getenv(
            "ECOSUMA_FIREBASE_CREDENTIALS_BASE64"
        ) ?: error(
            "Faltan las credenciales de Firebase"
        )

        val projectId = System.getenv(
            "ECOSUMA_FIREBASE_PROJECT_ID"
        ) ?: error(
            "Falta el identificador del proyecto Firebase"
        )

        val credencialesBytes = Base64
            .getDecoder()
            .decode(credencialesBase64)

        val credenciales = try {

            ByteArrayInputStream(
                credencialesBytes
            ).use { input ->

                GoogleCredentials.fromStream(input)
            }

        } finally {

            credencialesBytes.fill(0)
        }

        val opciones = FirebaseOptions.builder()
            .setCredentials(credenciales)
            .setProjectId(projectId)
            .build()

        firebaseApp = FirebaseApp.getApps()
            .firstOrNull { it.name == APP_NAME }
            ?: FirebaseApp.initializeApp(
                opciones,
                APP_NAME
            )

        return true
    }

    // Enviar una notificación a un dispositivo
    suspend fun enviarNotificacion(
        token: String,
        titulo: String,
        mensaje: String,
        datos: Map<String, String> = emptyMap(),
        canal: String = "ecosuma_general"
    ): ResultadoNotificacion =
        withContext(Dispatchers.IO) {

            if (!estaHabilitado()) {

                return@withContext ResultadoNotificacion(
                    enviada = false,
                    codigoError = "FIREBASE_DESHABILITADO",
                    reintentar = true
                )
            }

            if (token.isBlank() ||
                titulo.isBlank() ||
                mensaje.isBlank() ||
                canal.isBlank()
            ) {

                return@withContext ResultadoNotificacion(
                    enviada = false,
                    codigoError = "DATOS_INVALIDOS"
                )
            }

            inicializar()

            val app = checkNotNull(firebaseApp)

            try {

                val notificacion = Notification.builder()
                    .setTitle(titulo)
                    .setBody(mensaje)
                    .build()

                val configuracionAndroid =
                    AndroidConfig.builder()
                        .setPriority(
                            AndroidConfig.Priority.HIGH
                        )
                        .setNotification(
                            AndroidNotification.builder()
                                .setChannelId(canal)
                                .build()
                        )
                        .build()

                val mensajeFirebase = Message.builder()
                    .setToken(token)
                    .setNotification(notificacion)
                    .setAndroidConfig(
                        configuracionAndroid
                    )
                    .putAllData(datos)
                    .build()

                val mensajeId = FirebaseMessaging
                    .getInstance(app)
                    .send(mensajeFirebase)

                ResultadoNotificacion(
                    enviada = true,
                    mensajeId = mensajeId
                )

            } catch (e: FirebaseMessagingException) {

                val codigo = e.messagingErrorCode

                val tokenInvalido =
                    codigo == MessagingErrorCode.UNREGISTERED

                val reintentar =
                    codigo == MessagingErrorCode.UNAVAILABLE ||
                            codigo == MessagingErrorCode.INTERNAL ||
                            codigo == MessagingErrorCode.QUOTA_EXCEEDED

                ResultadoNotificacion(
                    enviada = false,
                    codigoError = codigo?.name
                        ?: e.errorCode.name,
                    tokenInvalido = tokenInvalido,
                    reintentar = reintentar
                )
            }
        }
}
