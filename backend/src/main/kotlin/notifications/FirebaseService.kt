package com.ecosuma.notifications

import com.ecosuma.firebase.FirebaseAdminApp
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.Notification
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class ResultadoNotificacion(
    val enviada: Boolean,
    val mensajeId: String? = null,
    val codigoError: String? = null,
    val tokenInvalido: Boolean = false,
    val reintentar: Boolean = false,
    val noReintentarAntes: OffsetDateTime? = null
)

object FirebaseService {
    fun estaHabilitado(): Boolean = System.getenv("ECOSUMA_FIREBASE_ENABLED") == "true"

    fun inicializar(): Boolean {
        if (!estaHabilitado()) return false
        FirebaseAdminApp.obtener()
        return true
    }

    suspend fun enviarNotificacion(
        token: String,
        titulo: String,
        mensaje: String,
        datos: Map<String, String> = emptyMap(),
        canal: String = "ecosuma_general"
    ): ResultadoNotificacion = withContext(Dispatchers.IO) {
        if (!estaHabilitado()) {
            return@withContext ResultadoNotificacion(
                enviada = false, codigoError = "FIREBASE_DESHABILITADO", reintentar = true
            )
        }
        if (token.isBlank() || titulo.isBlank() || mensaje.isBlank() || canal.isBlank()) {
            return@withContext ResultadoNotificacion(enviada = false, codigoError = "DATOS_INVALIDOS")
        }

        val app = FirebaseAdminApp.obtener()
        val notificacion = Notification.builder().setTitle(titulo).setBody(mensaje).build()
        val configAndroid = AndroidConfig.builder()
            .setPriority(AndroidConfig.Priority.HIGH)
            .setNotification(AndroidNotification.builder().setChannelId(canal).build())
            .build()
        val mensajeFirebase = Message.builder()
            .setToken(token)
            .setNotification(notificacion)
            .setAndroidConfig(configAndroid)
            .putAllData(datos)
            .build()

        try {
            val mensajeId = withTimeoutOrNull(30_000) {
                suspendCancellableCoroutine<String> { continuation ->
                    val envio = FirebaseMessaging.getInstance(app).sendAsync(mensajeFirebase)
                    continuation.invokeOnCancellation { envio.cancel(true) }
                    envio.addListener({
                        try {
                            continuation.resume(envio.get())
                        } catch (e: ExecutionException) {
                            continuation.resumeWithException(e.cause ?: e)
                        } catch (e: Exception) {
                            continuation.resumeWithException(e)
                        }
                    }, Executor { it.run() })
                }
            } ?: return@withContext ResultadoNotificacion(
                enviada = false, codigoError = "TIEMPO_AGOTADO", reintentar = true
            )
            ResultadoNotificacion(enviada = true, mensajeId = mensajeId)
        } catch (e: FirebaseMessagingException) {
            val codigo = e.messagingErrorCode
            val reintentar = codigo == MessagingErrorCode.UNAVAILABLE ||
                codigo == MessagingErrorCode.INTERNAL || codigo == MessagingErrorCode.QUOTA_EXCEEDED ||
                e.errorCode.name in setOf("UNAVAILABLE", "INTERNAL", "DEADLINE_EXCEEDED", "RESOURCE_EXHAUSTED")
            ResultadoNotificacion(
                enviada = false,
                codigoError = codigo?.name ?: e.errorCode.name,
                tokenInvalido = codigo == MessagingErrorCode.UNREGISTERED,
                reintentar = reintentar,
                noReintentarAntes = if (reintentar) retryAfter(e) else null
            )
        }
    }

    private fun retryAfter(error: FirebaseMessagingException): OffsetDateTime? {
        val header = error.httpResponse?.headers?.entries
            ?.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }?.value
        val valor = (if (header is Iterable<*>) header.firstOrNull() else header)?.toString()?.trim()
            ?: return null
        return runCatching {
            val segundos = valor.toLongOrNull()
            if (segundos != null) {
                OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(segundos.coerceIn(0, Int.MAX_VALUE.toLong()))
            } else {
                ZonedDateTime.parse(valor, DateTimeFormatter.RFC_1123_DATE_TIME).toOffsetDateTime()
            }
        }.getOrNull()
    }
}
