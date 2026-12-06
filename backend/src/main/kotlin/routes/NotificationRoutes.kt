package com.ecosuma.routes

import com.ecosuma.notifications.*
import com.ecosuma.models.AuthMessageResponse
import com.ecosuma.models.Role
import com.ecosuma.security.JwtService
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.*
import java.sql.SQLException
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.serialization.Serializable

@Serializable private data class NoLeidasDto(val noLeidas: Long)
@Serializable private data class LecturaDto(val fechaLectura: String)
@Serializable private data class ActualizarPreferenciaRequest(val habilitada: Boolean, val revisionEsperada: Long)
@Serializable private data class LecturaMasivaRequest(val idOperacion: String)
@Serializable private data class ConfirmarAnuncioRequest(val versionConfirmacion: Long)
@Serializable private data class ConfirmacionDto(val fechaConfirmacion: String)

@Serializable
private data class AnuncioRequest(
    val titulo: String,
    val mensaje: String,
    val fechaInicio: String,
    val ubicacion: String? = null,
    val fechaFin: String? = null,
    val prioridad: Int = 0,
    val requiereConfirmacion: Boolean = false
) {
    fun validar(): DatosAnuncio {
        validar007(titulo.isNotBlank() && titulo.codePointCount(0, titulo.length) <= 150 &&
            mensaje.isNotBlank() && (ubicacion == null || ubicacion.isNotBlank()) && prioridad >= 0)
        val inicio = parsearFecha007(fechaInicio)
        val fin = fechaFin?.let(::parsearFecha007)
        validar007(fin == null || fin.isAfter(inicio))
        return DatosAnuncio(titulo, mensaje, ubicacion, inicio, fin, prioridad, requiereConfirmacion)
    }
}

@Serializable
private data class EditarAnuncioRequest(
    val revisionEsperada: Long, val datos: AnuncioRequest, val cancelado: Boolean, val cambioEsencial: Boolean
)

internal fun Route.notificationRoutes(repo: NotificationRepository = NotificationRepository()) {
    authenticate("auth-jwt") {
        route("/api/dispositivos") {
            post {
                call.operacion007 {
                    call.respond(repo.registrar(it, call.receive<InstalacionRequest>(), login = false))
                }
            }
            put("/{id}/token") {
                call.operacion007 {
                    call.respond(repo.rotar(it, call.id007(), call.receive<RotacionRequest>()))
                }
            }
            post("/{id}/desvincular") {
                call.operacion007 {
                    if (repo.desvincular(it, call.id007(), call.receive<BajaDispositivoRequest>())) {
                        call.respond(HttpStatusCode.NoContent)
                    } else {
                        call.error007(HttpStatusCode.Conflict)
                    }
                }
            }
        }
        route("/api/notificaciones") {
            get("/preferencias") {
                call.operacion007 { call.respond(repo.preferencias(it)) }
            }
            put("/preferencias/{categoria}") {
                call.operacion007 {
                    val datos = call.receive<ActualizarPreferenciaRequest>()
                    validar007(datos.revisionEsperada >= 0)
                    call.respond(repo.actualizarPreferencia(
                        it, call.parameters["categoria"].orEmpty(), datos.habilitada, datos.revisionEsperada
                    ))
                }
            }
            post("/leer-todas") {
                call.operacion007 {
                    val id = uuid007(call.receive<LecturaMasivaRequest>().idOperacion)
                    call.respond(repo.leerTodas(it, id))
                }
            }
            get {
                call.operacion007 {
                    val fecha = call.fecha007("antesDeFecha")
                    val id = call.cursorId007()
                    validar007((fecha == null) == (id == null))
                    call.respond(repo.listar(it, call.bandera007("soloNoLeidas"), fecha, id, call.limite007()))
                }
            }
            get("/no-leidas") {
                call.operacion007 { call.respond(NoLeidasDto(repo.contar(it))) }
            }
            get("/{idPublico}") {
                call.operacion007 { call.respond(repo.detalle(it, uuid007(call.parameters["idPublico"].orEmpty()))) }
            }
            put("/{idPublico}/leida") {
                call.operacion007 {
                    call.respond(LecturaDto(repo.leer(it, uuid007(call.parameters["idPublico"].orEmpty()))))
                }
            }
        }
        route("/api/anuncios-destacados") {
            get {
                call.operacion007 {
                    val prioridad = call.filtro007("antesDePrioridad")?.let { valor ->
                        valor.toIntOrNull() ?: throw Solicitud007Invalida()
                    }
                    val fecha = call.fecha007("antesDeInicio")
                    val id = call.cursorId007()
                    validar007(listOf(prioridad, fecha, id).count { campo -> campo != null } in setOf(0, 3))
                    call.respond(repo.anuncios(it, call.bandera007("incluirConfirmados"), prioridad, fecha, id, call.limite007()))
                }
            }
            put("/{id}/confirmacion") {
                call.operacion007 {
                    val version = call.receive<ConfirmarAnuncioRequest>().versionConfirmacion
                    validar007(version > 0)
                    call.respond(ConfirmacionDto(repo.confirmar(it, call.id007(), version)))
                }
            }
        }
    }
    authenticate("auth-web-jwt") {
        route("/api/web/admin/anuncios-destacados") {
            get {
                call.operacion007(Role.ADMINISTRADOR) {
                    val activo = call.filtro007("activo")?.let { valor ->
                        valor.toBooleanStrictOrNull() ?: throw Solicitud007Invalida()
                    }
                    call.respond(repo.listarAnunciosAdmin(it, activo, call.cursorId007(), call.limite007()))
                }
            }
            get("/{id}") {
                call.operacion007(Role.ADMINISTRADOR) { call.respond(repo.detalleAnuncioAdmin(it, call.id007())) }
            }
            post {
                call.operacion007(Role.ADMINISTRADOR) {
                    call.respond(HttpStatusCode.Created, repo.crearAnuncio(it, call.receive<AnuncioRequest>().validar()))
                }
            }
            put("/{id}") {
                call.operacion007(Role.ADMINISTRADOR) {
                    val solicitud = call.receive<EditarAnuncioRequest>()
                    validar007(solicitud.revisionEsperada > 0)
                    call.respond(repo.editarAnuncio(it, call.id007(), solicitud.revisionEsperada,
                        solicitud.datos.validar(), solicitud.cancelado, solicitud.cambioEsencial))
                }
            }
            put("/{id}/publicar") {
                call.operacion007(Role.ADMINISTRADOR) { call.respond(repo.publicarAnuncio(it, call.id007(), true)) }
            }
            put("/{id}/desactivar") {
                call.operacion007(Role.ADMINISTRADOR) { call.respond(repo.publicarAnuncio(it, call.id007(), false)) }
            }
        }
    }
}

internal suspend fun ApplicationCall.operacion007(
    rol: Role = Role.CIUDADANO, bloque: suspend (SesionNotificaciones) -> Unit
) {
    response.headers.append(HttpHeaders.CacheControl, "no-store")
    val jwt = principal<JWTPrincipal>()
    val id = jwt?.payload?.subject?.toLongOrNull()
    val version = jwt?.payload?.getClaim(JwtService.TOKEN_VERSION_CLAIM)?.asLong()
    if (id == null || id <= 0 || version == null || version < 0) {
        error007(HttpStatusCode.Unauthorized)
        return
    }
    if (jwt.payload.getClaim("role").asString() != rol.name) {
        error007(HttpStatusCode.Forbidden)
        return
    }
    responderErrores007 { bloque(SesionNotificaciones(id, version)) }
}

internal suspend fun ApplicationCall.responderErrores007(bloque: suspend () -> Unit) {
    try {
        bloque()
    } catch (_: Solicitud007Invalida) {
        error007(HttpStatusCode.BadRequest)
    } catch (e: SQLException) {
        val mensajePrograma = when (e.sqlState) {
            "P0801", "P0901" -> "El estado actual no permite la operación"
            "P0802", "P0902" -> "La revisión cambió. Consulta el recurso nuevamente"
            "P0803", "P0903" -> "Faltan datos para publicar"
            "P0804", "P0904" -> "El vínculo o la vigencia del anuncio es incompatible"
            "P0805", "P0905" -> "La clave de alta ya se usó con otros datos"
            "P0906" -> "Se requiere un centro de acopio elegible"
            "P1301" -> "La revisión de la preferencia cambió. Consulta las preferencias nuevamente"
            else -> null
        }
        error007(when (e.sqlState) {
            "22023", "23502", "23514", "22001" -> HttpStatusCode.BadRequest
            "P0701" -> HttpStatusCode.Unauthorized
            "42501" -> HttpStatusCode.Forbidden
            "P0002" -> HttpStatusCode.NotFound
            "P0702", "P0705", "P0707", "P0801", "P0802", "P0804", "P0805",
            "P0901", "P0902", "P0904", "P0905", "P1301", "23505" -> HttpStatusCode.Conflict
            "P0803", "P0903", "P0906", "23503" -> HttpStatusCode.UnprocessableEntity
            "55P03", "40P01", "40001" -> HttpStatusCode.ServiceUnavailable
            else -> throw e
        }, mensajePrograma)
    }
}

private suspend fun ApplicationCall.error007(estado: HttpStatusCode, detalle: String? = null) {
    val mensaje = detalle ?: when (estado) {
        HttpStatusCode.BadRequest -> "Solicitud inválida"
        HttpStatusCode.Unauthorized -> "Sesión inválida o expirada"
        HttpStatusCode.Forbidden -> "Acceso denegado"
        HttpStatusCode.NotFound -> "Recurso no disponible"
        HttpStatusCode.Conflict -> "La credencial o la versión indicada no permite la operación"
        else -> "Operación temporalmente no disponible"
    }
    respond(estado, AuthMessageResponse(false, mensaje))
}

internal fun ApplicationCall.filtro007(name: String): String? =
    request.queryParameters.getAll(name)?.let {
        validar007(it.size == 1)
        it.single()
    }

private fun ApplicationCall.bandera007(name: String) =
    filtro007(name)?.let { it.toBooleanStrictOrNull() ?: throw Solicitud007Invalida() } ?: false

internal fun ApplicationCall.limite007() =
    filtro007("limite")?.let { it.toIntOrNull()?.takeIf { valor -> valor in 1..100 } ?: throw Solicitud007Invalida() } ?: 20

internal fun positivo007(valor: String?): Long =
    valor?.toLongOrNull()?.takeIf { it > 0 } ?: throw Solicitud007Invalida()

internal fun ApplicationCall.id007() = positivo007(parameters["id"])
private fun ApplicationCall.cursorId007() = filtro007("antesDeId")?.let(::positivo007)

internal fun ApplicationCall.fecha007(name: String) = filtro007(name)?.let(::parsearFecha007)

internal fun parsearFecha007(valor: String): OffsetDateTime {
    val fecha = try { OffsetDateTime.parse(valor) } catch (_: DateTimeParseException) { throw Solicitud007Invalida() }
    validar007(fecha.year in 1..9999)
    return fecha
}
