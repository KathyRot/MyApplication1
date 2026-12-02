package com.ecosuma.routes

import com.ecosuma.data.ConflictoDonacion
import com.ecosuma.data.DonacionRepository
import com.ecosuma.data.FiltrosDonacion
import com.ecosuma.data.ResolucionDonacion
import com.ecosuma.models.*
import com.ecosuma.notifications.SesionNotificaciones
import com.ecosuma.notifications.Solicitud007Invalida
import com.ecosuma.notifications.uuid007
import com.ecosuma.notifications.validar007
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.*
import java.sql.SQLException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable private data class CrearTipoRequest(val codigo: String, val nombre: String, val unidadMedida: UnidadDonacion)
@Serializable private data class EditarTipoRequest(val revisionEsperada: Long, val nombre: String, val unidadMedida: UnidadDonacion)
@Serializable private data class RevisionTipoRequest(val revisionEsperada: Long)
@Serializable private data class MotivoDonacionRequest(val motivo: String? = null)

internal fun Route.donacionRoutes(repo: DonacionRepository = DonacionRepository()) {
    authenticate("auth-jwt") {
        route("/api/donaciones") {
            consultas(repo, Role.CIUDADANO)
            post {
                call.operacionDonacion(Role.CIUDADANO) {
                    val datos = call.receive<AltaDonacionRequest>()
                    call.registrar(repo, it, Role.CIUDADANO, it.usuario, datos)
                }
            }
            put("/{id}/cancelar") {
                call.operacionDonacion(Role.CIUDADANO) {
                    val cuerpo = call.receiveText()
                    if (cuerpo.isNotBlank() && !call.request.contentType().match(ContentType.Application.Json)) {
                        call.respond(HttpStatusCode.UnsupportedMediaType,
                            AuthMessageResponse(false, "Usa application/json"))
                        return@operacionDonacion
                    }
                    val motivo = if (cuerpo.isBlank()) null else try {
                        Json.decodeFromString<MotivoDonacionRequest>(cuerpo).motivo
                    } catch (_: SerializationException) {
                        throw Solicitud007Invalida()
                    }
                    call.respond(repo.resolver(it, call.id007(), ResolucionDonacion.CANCELAR, motivo))
                }
            }
        }
    }
    authenticate("auth-web-jwt") {
        route("/api/web/acopio/donaciones") {
            consultas(repo, Role.ACOPIO)
            post {
                call.operacionDonacion(Role.ACOPIO) {
                    val solicitud = call.receive<AltaDonacionAcopioRequest>()
                    validar007(solicitud.idCiudadano > 0)
                    call.registrar(repo, it, Role.ACOPIO, solicitud.idCiudadano, solicitud.datos)
                }
            }
            put("/{id}/confirmar") {
                call.operacionDonacion(Role.ACOPIO) {
                    call.respond(repo.resolver(it, call.id007(), ResolucionDonacion.CONFIRMAR))
                }
            }
            put("/{id}/rechazar") {
                call.operacionDonacion(Role.ACOPIO) {
                    val motivo = call.receive<MotivoDonacionRequest>().motivo
                    validar007(!motivo.isNullOrBlank())
                    call.respond(repo.resolver(it, call.id007(), ResolucionDonacion.RECHAZAR, motivo))
                }
            }
        }
        route("/api/web/admin/donaciones") {
            consultas(repo, Role.ADMINISTRADOR)
            route("/tipos") {
                post {
                    call.operacionDonacion(Role.ADMINISTRADOR) {
                        val datos = call.receive<CrearTipoRequest>()
                        validar007(codigoTipo.matches(datos.codigo))
                        validarNombreTipo(datos.nombre)
                        val cambio = repo.crearTipo(it, datos.codigo, datos.nombre, datos.unidadMedida)
                        call.respond(if (cambio.aplicado) HttpStatusCode.Created else HttpStatusCode.OK, cambio)
                    }
                }
                put("/{id}") {
                    call.operacionDonacion(Role.ADMINISTRADOR) {
                        val datos = call.receive<EditarTipoRequest>()
                        validar007(datos.revisionEsperada > 0)
                        validarNombreTipo(datos.nombre)
                        call.respond(repo.editarTipo(it, call.id007(), datos.revisionEsperada, datos.nombre, datos.unidadMedida))
                    }
                }
                put("/{id}/desactivar") {
                    call.operacionDonacion(Role.ADMINISTRADOR) {
                        val revision = call.receive<RevisionTipoRequest>().revisionEsperada
                        validar007(revision > 0)
                        call.respond(repo.desactivarTipo(it, call.id007(), revision))
                    }
                }
            }
        }
    }
}

private fun Route.consultas(repo: DonacionRepository, rol: Role) {
    get {
        call.operacionDonacion(rol) { call.respond(repo.listar(it, rol, call.filtrosDonacion())) }
    }
    get("/{id}") {
        call.operacionDonacion(rol) { call.respond(repo.detalle(it, rol, call.id007())) }
    }
    get("/tipos") {
        call.operacionDonacion(rol) {
            val incluir = call.filtro007("incluirInactivos")?.let { valor ->
                valor.toBooleanStrictOrNull() ?: throw Solicitud007Invalida()
            } ?: false
            if (incluir && rol != Role.ADMINISTRADOR) {
                call.respond(HttpStatusCode.Forbidden, AuthMessageResponse(false, "El catálogo inactivo requiere administración"))
            } else {
                call.respond(repo.tipos(it, rol, incluir))
            }
        }
    }
}

private suspend fun ApplicationCall.registrar(
    repo: DonacionRepository, s: SesionNotificaciones, rol: Role, ciudadano: Long, datos: AltaDonacionRequest
) {
    val cambio = repo.registrar(s, rol, ciudadano, datos, datos.cantidadExacta(), uuid007(datos.claveIdempotencia))
    respond(if (cambio.aplicado) HttpStatusCode.Created else HttpStatusCode.OK, cambio)
}

private suspend fun ApplicationCall.operacionDonacion(rol: Role, operacion: suspend (SesionNotificaciones) -> Unit) =
    operacion007(rol) {
        try {
            operacion(it)
        } catch (e: ConflictoDonacion) {
            respond(HttpStatusCode.Conflict, e.respuesta)
        } catch (e: SQLException) {
            when (e.sqlState) {
                "22003", "23503" -> throw Solicitud007Invalida()
                "23505" -> respond(HttpStatusCode.Conflict,
                    ConflictoDonacionDto(false, "El código de tipo de donación está ocupado", "23505"))
                else -> throw e
            }
        }
    }

private fun ApplicationCall.filtrosDonacion(): FiltrosDonacion {
    val estado = filtro007("estado")?.let { valor ->
        EstadoDonacion.entries.firstOrNull { it.name == valor } ?: throw Solicitud007Invalida()
    }
    val desde = fecha007("desde")
    val hasta = fecha007("hasta")
    val antes = fecha007("antesDeFecha")
    val antesId = filtro007("antesDeId")?.let(::positivo007)
    validar007((desde == null || hasta == null || hasta.isAfter(desde)) && ((antes == null) == (antesId == null)))
    return FiltrosDonacion(estado, filtro007("idCentro")?.let(::positivo007),
        filtro007("idTipoDonacion")?.let(::positivo007), filtro007("idCampana")?.let(::positivo007),
        desde, hasta, antes, antesId, limite007())
}

private val codigoTipo = Regex("[A-Z][A-Z0-9_]{0,39}")

private fun validarNombreTipo(nombre: String) {
    val recortado = nombre.trim(' ')
    validar007(recortado.isNotBlank() && recortado.codePointCount(0, recortado.length) <= 150)
}
