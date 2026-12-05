package com.ecosuma.routes

import com.ecosuma.data.CentroAcopioRepository
import com.ecosuma.data.CentroMaterialRepository
import com.ecosuma.data.CentroMaterialRepository.CambioMaterial
import com.ecosuma.database.SecurityJdbc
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

internal fun Route.miCentroRoutes(jdbc: SecurityJdbc = SecurityJdbc()) {
    val centros = CentroAcopioRepository(jdbc)
    val materiales = CentroMaterialRepository(jdbc)

    authenticate("auth-web-jwt") {
        route("/api/web/acopio/mi-centro") {
            get {
                call.operacionAutenticada(Role.ACOPIO) { actor ->
                    val centro = centros.miCentro(actor)
                    if (centro == null) sinCentroAsignado() else respond(centro)
                }
            }

            put {
                call.operacionAutenticada(Role.ACOPIO, centroIndisponible = true) { actor ->
                    val datos = receive<ActualizarCentroRequest>()
                    if (!datos.validos()) entradaInvalida("Datos del centro inválidos")
                    respond(centros.actualizarMiCentro(actor, datos))
                }
            }

            route("/materiales") {
                get {
                    call.operacionAutenticada(Role.ACOPIO) { actor ->
                        val asignados = materiales.materialesDeMiCentro(actor)
                        if (asignados == null) sinCentroAsignado() else respond(asignados)
                    }
                }

                post {
                    call.operacionAutenticada(Role.ACOPIO) { actor ->
                        val datos = receive<AgregarCentroMaterialRequest>()
                        if (datos.idMaterial <= 0) entradaInvalida("ID de material inválido")
                        when (materiales.gestionarMaterial(actor, datos.idMaterial, activo = true, crear = true)) {
                            CambioMaterial.SIN_CENTRO -> sinCentroAsignado()
                            CambioMaterial.NO_ENCONTRADO -> errorWeb(HttpStatusCode.NotFound, "Material activo no encontrado")
                            CambioMaterial.YA_ASIGNADO -> errorWeb(HttpStatusCode.Conflict, "El material ya está asignado")
                            CambioMaterial.APLICADO -> respond(HttpStatusCode.Created, mapOf("idMaterial" to datos.idMaterial))
                        }
                    }
                }

                put("/{idMaterial}") {
                    call.operacionAutenticada(Role.ACOPIO) { actor ->
                        val id = idPositivo(parameters["idMaterial"]) ?: entradaInvalida("ID de material inválido")
                        val datos = receive<ActualizarCentroMaterialRequest>()
                        when (materiales.gestionarMaterial(actor, id, datos.activo, crear = false)) {
                            CambioMaterial.SIN_CENTRO -> sinCentroAsignado()
                            CambioMaterial.APLICADO -> respond(HttpStatusCode.NoContent)
                            else -> errorWeb(HttpStatusCode.NotFound, "Material o asignación no disponible")
                        }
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
