
package com.ecosuma.routes

import com.ecosuma.data.RecoveryRepository
import com.ecosuma.email.EmailService
import com.ecosuma.email.RecoveryEmailQueue
import com.ecosuma.models.ForgotPasswordRequest
import com.ecosuma.models.VerifyRecoveryCodeRequest
import com.ecosuma.models.VerifyRecoveryCodeResponse
import com.ecosuma.models.ResetPasswordRequest
import com.ecosuma.models.RecoveryMessageResponse
import com.ecosuma.security.PasswordService
import com.ecosuma.security.RecoverySecurityService
import com.ecosuma.security.RecoveryRateLimit
import io.ktor.http.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.recoveryRoutes(
    recoveryEmailQueue: RecoveryEmailQueue
) {

    val repository = RecoveryRepository()
    val seguridad = RecoverySecurityService

    route("/api/auth") {

        // SOLICITAR CODIGO DE RECUPERACION
        // Limite: 10 solicitudes por 15 minutos

        rateLimit(RecoveryRateLimit.SOLICITAR_CODIGO) {

            post("/forgot-password") {

                call.response.headers.append(
                    "Cache-Control",
                    "no-store"
                )

                val request =
                    call.receive<ForgotPasswordRequest>()

                val email = request.email.trim()

                if (!correoRecuperacionValido(email)) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        RecoveryMessageResponse(
                            success = false,
                            message = "Introduce un correo electronico valido."
                        )
                    )

                    return@post
                }

                // COMPROBAR DISPONIBILIDAD DEL CORREO

                if (!EmailService.estaHabilitado()) {

                    call.respond(
                        HttpStatusCode.ServiceUnavailable,
                        RecoveryMessageResponse(
                            success = false,
                            message = "El servicio de recuperacion no esta disponible temporalmente."
                        )
                    )

                    return@post
                }

                // ENCOLAR SOLICITUD DE RECUPERACION

                val aceptada =
                    recoveryEmailQueue.encolar(email)

                // COMPROBAR DISPONIBILIDAD DE LA COLA

                if (!aceptada) {

                    call.respond(
                        HttpStatusCode.ServiceUnavailable,
                        RecoveryMessageResponse(
                            success = false,
                            message = "El servicio de recuperacion no esta disponible temporalmente."
                        )
                    )

                    return@post
                }

                // RESPUESTA GENERICA PARA EVITAR
                // REVELAR CUENTAS REGISTRADAS

                call.respond(
                    HttpStatusCode.OK,
                    RecoveryMessageResponse(
                        success = true,
                        message = "Si el correo esta registrado y la solicitud es valida, recibiras un codigo de recuperacion."
                    )
                )
            }
        }

        // VERIFICAR CODIGO DE RECUPERACION
        // Limite: 20 solicitudes por 15 minutos

        rateLimit(RecoveryRateLimit.VERIFICAR_CODIGO) {

            post("/verify-code") {

                call.response.headers.append(
                    "Cache-Control",
                    "no-store"
                )

                val request =
                    call.receive<VerifyRecoveryCodeRequest>()

                val email = request.email.trim()
                val codigo = request.codigo.trim()

                if (!correoRecuperacionValido(email) ||
                    !seguridad.codigoValido(codigo)
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        VerifyRecoveryCodeResponse(
                            success = false,
                            message = "Introduce un correo valido y un codigo de seis digitos."
                        )
                    )

                    return@post
                }

                // VERIFICAR CODIGO Y GENERAR TOKEN

                val token = repository.verificarCodigo(
                    correo = email,
                    codigo = codigo
                )

                if (token == null) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        VerifyRecoveryCodeResponse(
                            success = false,
                            message = "El codigo es incorrecto, ha expirado o ya no es valido."
                        )
                    )

                    return@post
                }

                // DEVOLVER TOKEN TEMPORAL

                call.respond(
                    HttpStatusCode.OK,
                    VerifyRecoveryCodeResponse(
                        success = true,
                        message = "Codigo verificado correctamente.",
                        resetToken = token
                    )
                )
            }
        }

        // RESTABLECER CONTRASENA
        // Limite: 10 solicitudes por 15 minutos

        rateLimit(RecoveryRateLimit.RESTABLECER_PASSWORD) {

            post("/reset-password") {

                call.response.headers.append(
                    "Cache-Control",
                    "no-store"
                )

                val request =
                    call.receive<ResetPasswordRequest>()

                val token = request.resetToken

                val nuevaPassword =
                    request.nuevaPassword

                val confirmarPassword =
                    request.confirmarPassword

                // VALIDAR FORMATO DEL TOKEN

                if (!seguridad.tokenValido(token)) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        RecoveryMessageResponse(
                            success = false,
                            message = "El token de recuperacion no es valido."
                        )
                    )

                    return@post
                }

                // VALIDAR REQUISITOS DE CONTRASENA

                if (!PasswordService.isValidPassword(
                        nuevaPassword
                    )
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        RecoveryMessageResponse(
                            success = false,
                            message = "La contrasena debe contener al menos ocho caracteres, una mayuscula, una minuscula y un numero, sin superar 72 bytes."
                        )
                    )

                    return@post
                }

                // COMPROBAR CONFIRMACION

                if (nuevaPassword != confirmarPassword) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        RecoveryMessageResponse(
                            success = false,
                            message = "Las contrasenas no coinciden."
                        )
                    )

                    return@post
                }

                // ACTUALIZAR CONTRASENA Y CONSUMIR TOKEN

                val actualizado =
                    repository.restablecerPassword(
                        token = token,
                        nuevaPassword = nuevaPassword
                    )

                if (!actualizado) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        RecoveryMessageResponse(
                            success = false,
                            message = "La solicitud de recuperacion ha expirado o ya no es valida."
                        )
                    )

                    return@post
                }

                // RESPUESTA EXITOSA

                call.respond(
                    HttpStatusCode.OK,
                    RecoveryMessageResponse(
                        success = true,
                        message = "Contrasena restablecida correctamente. Ya puedes iniciar sesion."
                    )
                )
            }
        }
    }
}

// VALIDAR CORREO ELECTRONICO

private fun correoRecuperacionValido(
    correo: String
): Boolean {

    if (correo.isBlank() || correo.length > 150) {
        return false
    }

    return correo.matches(
        Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    )
}
