
package com.ecosuma

import com.ecosuma.security.RecoveryRateLimit
import com.ecosuma.security.configureRecoveryRateLimit
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.response.respondText
import io.ktor.server.routing.*
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class RecoveryRateLimitTest {

    @Test
    fun limitesDeRecuperacionFuncionanCorrectamente() =
        testApplication {

            environment {
                config = io.ktor.server.config.MapApplicationConfig()
            }

            application {

                configureRecoveryRateLimit()

                routing {

                    rateLimit(
                        RecoveryRateLimit.SOLICITAR_CODIGO
                    ) {
                        post("/test/forgot-password") {
                            call.respondText("OK")
                        }
                    }

                    rateLimit(
                        RecoveryRateLimit.VERIFICAR_CODIGO
                    ) {
                        post("/test/verify-code") {
                            call.respondText("OK")
                        }
                    }

                    rateLimit(
                        RecoveryRateLimit.RESTABLECER_PASSWORD
                    ) {
                        post("/test/reset-password") {
                            call.respondText("OK")
                        }
                    }
                }
            }

            // Solicitar codigo: permitir 10 solicitudes

            repeat(10) {

                val response = client.post(
                    "/test/forgot-password"
                )

                assertEquals(
                    HttpStatusCode.OK,
                    response.status
                )
            }

            // Rechazar la solicitud numero 11

            assertEquals(
                HttpStatusCode.TooManyRequests,
                client.post(
                    "/test/forgot-password"
                ).status
            )

            // Verificar codigo: permitir 20 solicitudes

            repeat(20) {

                val response = client.post(
                    "/test/verify-code"
                )

                assertEquals(
                    HttpStatusCode.OK,
                    response.status
                )
            }

            // Rechazar la solicitud numero 21

            assertEquals(
                HttpStatusCode.TooManyRequests,
                client.post(
                    "/test/verify-code"
                ).status
            )

            // Restablecer password: permitir 10 solicitudes

            repeat(10) {

                val response = client.post(
                    "/test/reset-password"
                )

                assertEquals(
                    HttpStatusCode.OK,
                    response.status
                )
            }

            // Rechazar la solicitud numero 11

            assertEquals(
                HttpStatusCode.TooManyRequests,
                client.post(
                    "/test/reset-password"
                ).status
            )
        }
}
