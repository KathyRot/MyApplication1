package com.ecosuma.routes

import com.ecosuma.data.CentroMaterialRepository
import com.ecosuma.data.CentroMaterialRepository.CambioMaterial
import com.ecosuma.models.ActualizarCentroMaterialRequest
import com.ecosuma.models.ActualizarCentroRequest
import com.ecosuma.models.AgregarCentroMaterialRequest
import com.ecosuma.models.Role
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.miCentroRoutes() {
    val repository = CentroMaterialRepository()

    authenticate("auth-web-jwt") {
        route("/api/web/acopio/mi-centro") {
            get {
                val idUsuario = call.trabajadorAcopio() ?: return@get
                val centro = repository.miCentro(idUsuario)
                if (centro == null) call.sinCentroAsignado() else call.respond(centro)
            }

            put {
                val idUsuario = call.trabajadorAcopio() ?: return@put
                val datos = call.receive<ActualizarCentroRequest>()
                if (!datos.validos()) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Datos del centro inválidos"))
                    return@put
                }
                val centro = repository.actualizarCentro(idUsuario, datos)
                if (centro == null) call.sinCentroAsignado() else call.respond(centro)
            }

            route("/materiales") {
                get {
                    val idUsuario = call.trabajadorAcopio() ?: return@get
                    val materiales = repository.materialesDeMiCentro(idUsuario)
                    if (materiales == null) call.sinCentroAsignado() else call.respond(materiales)
                }

                post {
                    val idUsuario = call.trabajadorAcopio() ?: return@post
                    val datos = call.receive<AgregarCentroMaterialRequest>()
                    if (datos.idMaterial <= 0) {
                        call.respond(HttpStatusCode.BadRequest, mapOf("error" to "ID de material inválido"))
                        return@post
                    }
                    when (repository.agregarMaterial(idUsuario, datos.idMaterial)) {
                        null -> call.sinCentroAsignado()
                        CambioMaterial.NO_ENCONTRADO ->
                            call.respond(HttpStatusCode.NotFound, mapOf("error" to "Material activo no encontrado"))
                        CambioMaterial.YA_ASIGNADO ->
                            call.respond(HttpStatusCode.Conflict, mapOf("error" to "El material ya está asignado"))
                        CambioMaterial.APLICADO ->
                            call.respond(HttpStatusCode.Created, mapOf("idMaterial" to datos.idMaterial))
                    }
                }

                put("/{idMaterial}") {
                    val idUsuario = call.trabajadorAcopio() ?: return@put
                    val idMaterial = call.parameters["idMaterial"]?.toLongOrNull()
                    if (idMaterial == null || idMaterial <= 0) {
                        call.respond(HttpStatusCode.BadRequest, mapOf("error" to "ID de material inválido"))
                        return@put
                    }
                    val datos = call.receive<ActualizarCentroMaterialRequest>()
                    when (repository.actualizarMaterial(idUsuario, idMaterial, datos.activo)) {
                        null -> call.sinCentroAsignado()
                        CambioMaterial.APLICADO -> call.respond(HttpStatusCode.NoContent)
                        else -> call.respond(
                            HttpStatusCode.NotFound,
                            mapOf("error" to "Material o asignación no disponible")
                        )
                    }
                }
            }
        }
    }
}

internal fun ActualizarCentroRequest.validos(): Boolean =
    nombre.isNotBlank() && direccion.isNotBlank() &&
        ((latitud == null) == (longitud == null)) &&
        (latitud == null || latitud in -90.0..90.0) &&
        (longitud == null || longitud in -180.0..180.0)

private suspend fun ApplicationCall.trabajadorAcopio(): Long? =
    usuarioWeb(Role.ACOPIO)

internal suspend fun ApplicationCall.usuarioWeb(rol: Role): Long? {
    val payload = principal<JWTPrincipal>()?.payload
    val id = payload?.subject?.toLongOrNull()
    if (payload != null && id != null && id > 0 && payload.getClaim("role").asString() == rol.name) {
        return id
    }
    val mensaje = when (rol) {
        Role.ACOPIO -> "Operación exclusiva del personal de acopio"
        Role.ADMINISTRADOR -> "Operación exclusiva del personal administrador"
        Role.CIUDADANO -> "Operación exclusiva de ciudadanos"
    }
    respond(HttpStatusCode.Forbidden, mapOf("error" to mensaje))
    return null
}

internal suspend fun ApplicationCall.sinCentroAsignado() {
    respond(HttpStatusCode.Forbidden, mapOf("error" to "No tienes un centro de acopio activo asignado"))
}
