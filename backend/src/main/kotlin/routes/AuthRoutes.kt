
package com.ecosuma.routes

import com.ecosuma.data.PostgresUserRepository
import com.ecosuma.data.LoginChannel
import com.ecosuma.database.DatabaseFactory
import com.ecosuma.database.JdbcPool
import com.ecosuma.notifications.NotificationRepository
import com.ecosuma.notifications.SesionNotificaciones
import com.ecosuma.notifications.notificacionesHabilitadas
import com.ecosuma.models.AuthLoginRequest
import com.ecosuma.models.AuthLoginResponse
import com.ecosuma.models.Role
import com.ecosuma.models.toAuthDto
import com.ecosuma.security.JwtService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route

fun Route.authRoutes() = authRoutes(PostgresUserRepository())

internal fun Route.authRoutes(userRepository: PostgresUserRepository) {
    route("/api/auth") {

        // Inicio de sesión exclusivo para la aplicación móvil
        post("/login") {

            procesarInicioSesion(
                call = call,
                userRepository = userRepository,
                canal = LoginChannel.MOBILE,
                rolesPermitidos = setOf(
                    Role.CIUDADANO
                ),
                mensajeAccesoDenegado =
                    "Esta aplicación está destinada " +
                            "exclusivamente a ciudadanos. " +
                            "Por favor, accede mediante la aplicación web."
            )
        }

        // Inicio de sesión exclusivo para Laravel
        post("/web/login") {

            procesarInicioSesion(
                call = call,
                userRepository = userRepository,
                canal = LoginChannel.WEB,
                rolesPermitidos = setOf(
                    Role.ADMINISTRADOR,
                    Role.ACOPIO
                ),
                mensajeAccesoDenegado =
                    "El acceso a la aplicación web está " +
                            "reservado para administradores y " +
                            "personal de centros de acopio."
            )
        }
    }
}

// Función compartida para autenticar usuarios
private suspend fun procesarInicioSesion(
    call: ApplicationCall,
    userRepository: PostgresUserRepository,
    canal: LoginChannel,
    rolesPermitidos: Set<Role>,
    mensajeAccesoDenegado: String
) {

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

        return
    }

    // Validar formato del correo electrónico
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

        return
    }

    // Autenticar usuario mediante PostgreSQL
    val user = userRepository.authenticate(
        email,
        password,
        canal
    )

    if (user == null) {
        // Mantener el 403 histórico únicamente para credenciales válidas del otro canal.
        val otroCanal = if (canal == LoginChannel.MOBILE) LoginChannel.WEB else LoginChannel.MOBILE
        if (userRepository.authenticate(email, password, otroCanal) != null) {
            call.respond(HttpStatusCode.Forbidden, AuthLoginResponse(false, mensajeAccesoDenegado))
            return
        }

        call.respond(
            HttpStatusCode.Unauthorized,
            AuthLoginResponse(
                success = false,
                message = "Correo o contraseña incorrectos"
            )
        )

        return
    }

    // Verificar permisos según la aplicación
    if (user.role !in rolesPermitidos) {

        call.respond(
            HttpStatusCode.Forbidden,
            AuthLoginResponse(
                success = false,
                message = mensajeAccesoDenegado
            )
        )

        return
    }

    // Generar JWT con la versión real del usuario
    val token = JwtService.generateToken(
        userId = user.id,
        role = user.role,
        versionToken = user.versionToken
    )

    // Evitar almacenar el token en caché
    call.response.headers.append(
        "Cache-Control",
        "no-store"
    )

    val instalacion = request.instalacion
    call.responderErrores007 {
        val vinculacion = if (instalacion != null && user.role == Role.CIUDADANO) {
            if (!notificacionesHabilitadas()) {
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    AuthLoginResponse(false, "Registro de instalación temporalmente no disponible")
                )
                return@responderErrores007
            }
            NotificationRepository { DatabaseFactory.getConnection(JdbcPool.API) }
                .registrar(SesionNotificaciones(user.id, user.versionToken), instalacion, login = true)
        } else null

        call.respond(
            HttpStatusCode.OK,
            AuthLoginResponse(
                success = true,
                message = "Bienvenido, ${user.nombre}",
                token = token,
                user = user.toAuthDto(),
                vinculacion = vinculacion
            )
        )
    }
}
