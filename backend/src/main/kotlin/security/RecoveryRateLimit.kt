
package com.ecosuma.security

import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.plugins.ratelimit.*
import java.net.InetAddress
import kotlin.time.Duration.Companion.minutes

object RecoveryRateLimit {

    val SOLICITAR_CODIGO =
        RateLimitName("recuperacion-solicitar")

    val VERIFICAR_CODIGO =
        RateLimitName("recuperacion-verificar")

    val RESTABLECER_PASSWORD =
        RateLimitName("recuperacion-restablecer")
}

fun Application.configureRecoveryRateLimit() {

    install(RateLimit) {

        // Solicitar codigo de recuperacion

        register(RecoveryRateLimit.SOLICITAR_CODIGO) {

            rateLimiter(
                limit = 10,
                refillPeriod = 15.minutes
            )

            requestKey { call ->
                obtenerClaveCliente(call)
            }
        }

        // Verificar codigo de recuperacion

        register(RecoveryRateLimit.VERIFICAR_CODIGO) {

            rateLimiter(
                limit = 20,
                refillPeriod = 15.minutes
            )

            requestKey { call ->
                obtenerClaveCliente(call)
            }
        }

        // Restablecer contrasena

        register(RecoveryRateLimit.RESTABLECER_PASSWORD) {

            rateLimiter(
                limit = 10,
                refillPeriod = 15.minutes
            )

            requestKey { call ->
                obtenerClaveCliente(call)
            }
        }
    }
}

// IDENTIFICAR AL CLIENTE

private fun obtenerClaveCliente(
    call: ApplicationCall
): String {

    val confiarProxyRailway =
        System.getenv(
            "ECOSUMA_TRUST_RAILWAY_PROXY"
        ) == "true"

    // UTILIZAR CABECERA DEL PROXY
    // SOLO EN UN ENTORNO DE CONFIANZA

    if (confiarProxyRailway) {

        val ipRailway = call.request.headers
            .getAll("X-Real-IP")
            ?.singleOrNull()
            ?.trim()

        if (ipRailway != null) {

            val ipNormalizada =
                normalizarIp(ipRailway)

            if (ipNormalizada != null) {

                return ipNormalizada
            }
        }
    }

    // CONEXION DIRECTA O CABECERA INVALIDA

    val ipDirecta =
        call.request.local.remoteAddress

    return normalizarIp(ipDirecta)
        ?: ipDirecta
}

// VALIDAR Y NORMALIZAR DIRECCIONES IP

private fun normalizarIp(
    ip: String
): String? {

    if (ip.isBlank() || ip.length > 45) {

        return null
    }

    // VALIDAR IPv4

    if (!ip.contains(":")) {

        val partes = ip.split(".")

        if (partes.size != 4) {

            return null
        }

        val numeros = partes.map { parte ->

            if (!parte.matches(
                    Regex("[0-9]{1,3}")
                )
            ) {

                return null
            }

            val numero =
                parte.toIntOrNull()
                    ?: return null

            if (numero !in 0..255) {

                return null
            }

            numero
        }

        return numeros.joinToString(".")
    }

    // VALIDAR IPv6

    if (!ip.matches(
            Regex("[0-9a-fA-F:.]+")
        )
    ) {

        return null
    }

    return try {

        InetAddress.getByName(ip)
            .hostAddress

    } catch (error: Exception) {

        null
    }
}
