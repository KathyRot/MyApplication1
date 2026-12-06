
package com.ecosuma.routes

import com.ecosuma.data.PerfilRepository
import com.ecosuma.security.JwtService
import com.ecosuma.models.AuthMessageResponse
import com.ecosuma.models.Role
import com.ecosuma.security.PasswordService
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class PerfilCiudadanoResponse(
    val id: Long,
    val nombre: String,
    val apellido: String,
    val fullName: String,
    val email: String,
    val telefono: String?,
    val role: Role,
    val fechaRegistro: String,
    val colonia: String? = null,
    val avatarUrl: String? = null,
    val fechaActualizacion: String? = null
)

@Serializable
data class ActualizarPerfilRequest(
    val nombre: String,
    val apellido: String,
    val telefono: String? = null,
    val colonia: String? = null
)

@Serializable
data class CambiarPasswordRequest(
    val passwordActual: String,
    val nuevaPassword: String,
    val confirmarPassword: String
)

fun Route.perfilRoutes() {

    val perfilRepository = PerfilRepository()
    personalizacionRoutes()

    authenticate("auth-jwt") {

        route("/api/perfil") {

            // CONSULTAR PERFIL
            get {

                val usuarioId =
                    call.principal<JWTPrincipal>()
                        ?.payload?.subject?.toLongOrNull()

                val version = call.principal<JWTPrincipal>()?.payload
                    ?.getClaim(JwtService.TOKEN_VERSION_CLAIM)?.asLong()

                if (usuarioId == null || usuarioId <= 0 || version == null || version < 0) {

                    call.respond(
                        HttpStatusCode.Unauthorized,
                        AuthMessageResponse(
                            false,
                            "Sesión inválida"
                        )
                    )

                    return@get
                }

                val usuario =
                    perfilRepository.consultar(usuarioId, version)

                if (usuario == null ||
                    !usuario.activo ||
                    usuario.role != Role.CIUDADANO
                ) {

                    call.respond(
                        HttpStatusCode.Unauthorized,
                        AuthMessageResponse(
                            false,
                            "Cuenta no disponible"
                        )
                    )

                    return@get
                }

                val perfil = PerfilCiudadanoResponse(
                    id = usuario.id,
                    nombre = usuario.nombre,
                    apellido = usuario.apellido,
                    fullName = usuario.fullName,
                    email = usuario.email,
                    telefono = usuario.telefono,
                    role = usuario.role,
                    fechaRegistro =
                        usuario.fechaRegistro.toString(),
                    colonia = usuario.colonia,
                    avatarUrl = usuario.avatarUrl,
                    fechaActualizacion =
                        usuario.fechaActualizacion?.toString()
                )

                call.respond(
                    HttpStatusCode.OK,
                    perfil
                )
            }

            // ACTUALIZAR PERFIL
            put {

                val usuarioId =
                    call.principal<JWTPrincipal>()
                        ?.payload?.subject?.toLongOrNull()

                val version = call.principal<JWTPrincipal>()?.payload
                    ?.getClaim(JwtService.TOKEN_VERSION_CLAIM)?.asLong()

                if (usuarioId == null || usuarioId <= 0 || version == null || version < 0) {

                    call.respond(
                        HttpStatusCode.Unauthorized,
                        AuthMessageResponse(
                            false,
                            "Sesión inválida"
                        )
                    )

                    return@put
                }

                val solicitud =
                    call.receive<ActualizarPerfilRequest>()

                val nombre = solicitud.nombre.trim()
                val apellido = solicitud.apellido.trim()

                val telefono = solicitud.telefono
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }

                val colonia = solicitud.colonia?.trim()

                if (nombre.isBlank() ||
                    apellido.isBlank() ||
                    nombre.length > 100 ||
                    apellido.length > 100
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "Ingresa un nombre y apellido válidos"
                        )
                    )

                    return@put
                }

                val telefonoRegex =
                    Regex("^\\+?[0-9]{10,15}$")

                if (telefono != null &&
                    !telefonoRegex.matches(telefono)
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "Ingresa un teléfono válido"
                        )
                    )

                    return@put
                }

                // VALIDAR COLONIA
                if (colonia != null &&
                    (colonia.isBlank() || colonia.length > 150)
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "Ingresa una colonia válida de hasta 150 caracteres"
                        )
                    )

                    return@put
                }

                val actualizado =
                    perfilRepository.actualizarPerfil(
                        usuarioId = usuarioId,
                        version = version,
                        nombre = nombre,
                        apellido = apellido,
                        telefono = telefono,
                        colonia = colonia
                    )

                if (!actualizado) {

                    call.respond(
                        HttpStatusCode.Conflict,
                        AuthMessageResponse(
                            false,
                            "No se pudo actualizar el perfil"
                        )
                    )

                    return@put
                }

                call.respond(
                    HttpStatusCode.OK,
                    AuthMessageResponse(
                        true,
                        "Perfil actualizado correctamente"
                    )
                )
            }

            // CAMBIAR CONTRASEÑA
            put("/password") {

                val usuarioId =
                    call.principal<JWTPrincipal>()
                        ?.payload?.subject?.toLongOrNull()

                val version = call.principal<JWTPrincipal>()?.payload
                    ?.getClaim(JwtService.TOKEN_VERSION_CLAIM)?.asLong()

                if (usuarioId == null || usuarioId <= 0 || version == null || version < 0) {

                    call.respond(
                        HttpStatusCode.Unauthorized,
                        AuthMessageResponse(
                            false,
                            "Sesión inválida"
                        )
                    )

                    return@put
                }

                val solicitud =
                    call.receive<CambiarPasswordRequest>()

                if (solicitud.passwordActual.isBlank()) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "Escribe tu contraseña actual"
                        )
                    )

                    return@put
                }

                if (!PasswordService.isValidPassword(
                        solicitud.nuevaPassword
                    )
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "La contraseña debe contener al menos " +
                                    "8 caracteres, una mayúscula, " +
                                    "una minúscula y un número, " +
                                    "sin superar 72 bytes"
                        )
                    )

                    return@put
                }

                if (solicitud.nuevaPassword !=
                    solicitud.confirmarPassword
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "Las contraseñas no coinciden"
                        )
                    )

                    return@put
                }

                if (solicitud.passwordActual ==
                    solicitud.nuevaPassword
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "La nueva contraseña debe ser " +
                                    "diferente de la actual"
                        )
                    )

                    return@put
                }

                val hashAnterior = perfilRepository.contextoPassword(usuarioId, version)

                if (hashAnterior == null) {

                    call.respond(
                        HttpStatusCode.Unauthorized,
                        AuthMessageResponse(
                            false,
                            "Cuenta no disponible"
                        )
                    )

                    return@put
                }

                val passwordCorrecta =
                    withContext(Dispatchers.Default) {

                        PasswordService.verify(
                            solicitud.passwordActual,
                            hashAnterior
                        )
                    }

                if (!passwordCorrecta) {

                    call.respond(
                        HttpStatusCode.Forbidden,
                        AuthMessageResponse(
                            false,
                            "La contraseña actual es incorrecta"
                        )
                    )

                    return@put
                }

                val nuevoHash =
                    withContext(Dispatchers.Default) {

                        PasswordService.hash(
                            solicitud.nuevaPassword
                        )
                    }

                val actualizado =
                    perfilRepository.actualizarPassword(
                        usuarioId = usuarioId,
                        version = version,
                        hashAnterior = hashAnterior,
                        nuevoHash = nuevoHash
                    )

                if (!actualizado) {

                    call.respond(
                        HttpStatusCode.Conflict,
                        AuthMessageResponse(
                            false,
                            "No se pudo cambiar la contraseña"
                        )
                    )

                    return@put
                }

                call.respond(
                    HttpStatusCode.OK,
                    AuthMessageResponse(
                        true,
                        "Contraseña actualizada correctamente"
                    )
                )
            }
        }
    }
}
