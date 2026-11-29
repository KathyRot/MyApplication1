
package com.ecosuma.routes

import com.ecosuma.data.PostgresUserRepository
import com.ecosuma.models.AuthLoginRequest
import com.ecosuma.models.AuthLoginResponse
import com.ecosuma.models.Role
import com.ecosuma.models.toAuthDto
import com.ecosuma.security.JwtService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route

fun Route.authRoutes() {

    val userRepository = PostgresUserRepository()

    route("/api/auth") {

        post("/login") {

            val request = call.receive<AuthLoginRequest>()

            val email = request.email.trim()
            val password = request.password

            // Validar campos obligatorios
            if (email.isBlank() || password.isBlank()) {

                call.respond(
                    HttpStatusCode.BadRequest,
                    AuthLoginResponse(
                        success = false,
                        message = "Escribe tu correo y contraseña"
                    )
                )

                return@post
            }

            // Validar formato del correo
            val emailRegex = Regex(
                "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"
            )

            if (email.length > 150 ||
                !emailRegex.matches(email)
            ) {

                call.respond(
                    HttpStatusCode.BadRequest,
                    AuthLoginResponse(
                        success = false,
                        message = "Ingresa un correo válido"
                    )
                )

                return@post
            }

            // Autenticar usuario real de PostgreSQL
            val user = userRepository.authenticate(
                email,
                password
            )

            if (user == null) {

                call.respond(
                    HttpStatusCode.Unauthorized,
                    AuthLoginResponse(
                        success = false,
                        message = "Correo o contraseña incorrectos"
                    )
                )

                return@post
            }

            // Permitir exclusivamente ciudadanos
            if (user.role != Role.CIUDADANO) {

                call.respond(
                    HttpStatusCode.Forbidden,
                    AuthLoginResponse(
                        success = false,
                        message = "Esta aplicación está destinada " +
                                "exclusivamente a ciudadanos. " +
                                "Por favor, accede mediante " +
                                "la aplicación web."
                    )
                )

                return@post
            }

            // Generar token JWT
            val token = JwtService.generateToken(
                userId = user.id,
                role = user.role
            )

            // Enviar respuesta al frontend
            call.respond(
                HttpStatusCode.OK,
                AuthLoginResponse(
                    success = true,
                    message = "Bienvenido, ${user.nombre}",
                    token = token,
                    user = user.toAuthDto()
                )
            )
        }
    }
}
