
package com.ecosuma.email

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.io.IOException

object EmailService {

    private const val API_URL =
        "https://api.brevo.com/v3/smtp/email"

    private val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    fun estaHabilitado(): Boolean {

        return !System.getenv(
            "ECOSUMA_BREVO_API_KEY"
        ).isNullOrBlank() &&
                !System.getenv(
                    "ECOSUMA_EMAIL_SENDER"
                ).isNullOrBlank()
    }

    suspend fun enviarCorreo(
        destinatario: String,
        asunto: String,
        mensaje: String
    ): Boolean = withContext(Dispatchers.IO) {

        val apiKey = System.getenv(
            "ECOSUMA_BREVO_API_KEY"
        )

        val senderEmail = System.getenv(
            "ECOSUMA_EMAIL_SENDER"
        )

        val senderName = System.getenv(
            "ECOSUMA_EMAIL_SENDER_NAME"
        ) ?: "EcoSuma"

        if (apiKey.isNullOrBlank() ||
            senderEmail.isNullOrBlank() ||
            destinatario.isBlank() ||
            asunto.isBlank() ||
            mensaje.isBlank()
        ) {
            return@withContext false
        }

        val body = buildJsonObject {

            put("sender", buildJsonObject {
                put("name", senderName)
                put("email", senderEmail)
            })

            put("to", buildJsonArray {
                add(buildJsonObject {
                    put("email", destinatario)
                })
            })

            put("subject", asunto)
            put("textContent", mensaje)
        }.toString()

        val request = HttpRequest.newBuilder()
            .uri(URI.create(API_URL))
            .timeout(Duration.ofSeconds(20))
            .header("api-key", apiKey)
            .header("accept", "application/json")
            .header(
                "Content-Type",
                "application/json"
            )
            .POST(
                HttpRequest.BodyPublishers.ofString(body)
            )
            .build()

        try {

            val response = client.send(
                request,
                HttpResponse.BodyHandlers.discarding()
            )

            response.statusCode() in 200..299

        } catch (e: IOException) {

            false

        } catch (e: InterruptedException) {

            Thread.currentThread().interrupt()
            false
        }
    }

    suspend fun enviarCodigoRecuperacion(
        destinatario: String,
        codigo: String
    ): Boolean {

        require(codigo.matches(Regex("[0-9]{6}"))) {
            "El codigo debe contener seis digitos"
        }

        val asunto =
            "EcoSuma - Recuperacion de contrasena"

        val mensaje = """
            Hola:

            Recibimos una solicitud para recuperar
            tu contrasena de EcoSuma.

            Tu codigo de verificacion es:

            $codigo

            No compartas este codigo con nadie.

            Si no solicitaste recuperar tu contrasena,
            puedes ignorar este mensaje.

            Atentamente,
            Equipo EcoSuma
        """.trimIndent()

        return enviarCorreo(
            destinatario,
            asunto,
            mensaje
        )
    }
}
