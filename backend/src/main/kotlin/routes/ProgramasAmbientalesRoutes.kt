package com.ecosuma.routes

import com.ecosuma.data.*
import com.ecosuma.models.CampanaRequest
import com.ecosuma.models.Role
import com.ecosuma.models.TallerRequest
import com.ecosuma.notifications.validar007
import com.ecosuma.notifications.uuid007
import com.ecosuma.notifications.SesionNotificaciones
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.*
import java.time.OffsetDateTime
import kotlinx.serialization.Serializable

@Serializable private data class AltaPrograma<R>(val claveIdempotencia: String, val datos: R)
@Serializable private data class EdicionPrograma<R>(val revisionEsperada: Long, val datos: R)
@Serializable private data class RevisionPrograma(val revisionEsperada: Long)
@Serializable private data class VinculoPrograma(val revisionEsperada: Long, val idAnuncio: Long)
@Serializable private data class CancelacionPrograma(
    val revisionEsperada: Long, val motivo: String, val fechaFinAvisoCancelacion: String? = null
)

internal fun Route.programasAmbientalesRoutes(repo: ProgramasAmbientalesRepository = ProgramasAmbientalesRepository()) {
    authenticate("auth-jwt") {
        route("/api/talleres") { ciudadano(Talleres, repo) }
        route("/api/campanas") {
            ciudadano(Campanas, repo)
            consultasPorCentro(repo, Role.CIUDADANO)
            centros(repo, Role.CIUDADANO)
        }
    }
    authenticate("auth-web-jwt") {
        route("/api/web/admin/talleres") {
            administrar(Talleres, repo) { datos: TallerRequest -> datos.argumentos(::parsearFecha007) }
        }
        route("/api/web/admin/campanas") {
            administrar(Campanas, repo) { datos: CampanaRequest -> datos.argumentos(::parsearFecha007) }
            consultasPorCentro(repo, Role.ADMINISTRADOR)
            centros(repo, Role.ADMINISTRADOR)
            put("/{id}/centros/{idCentro}/asignar") { call.cambiarCentro(repo, true) }
            put("/{id}/centros/{idCentro}/desactivar") { call.cambiarCentro(repo, false) }
        }
        route("/api/web/acopio/campanas") { consultasPorCentro(repo, Role.ACOPIO) }
    }
}

private inline fun <reified T : Any> Route.ciudadano(programa: ProgramaAmbiental<T>, repo: ProgramasAmbientalesRepository) {
    get {
        call.operacion007 { actor ->
            val (inicio, id) = call.cursorVisible()
            call.respond(repo.visibles(programa, actor, inicio, id, call.limite007()))
        }
    }
    get("/{id}") {
        call.operacion007 { call.respond(repo.visible(programa, it, call.id007())) }
    }
}

private inline fun <reified T : Any, reified R : Any> Route.administrar(
    programa: ProgramaAmbiental<T>, repo: ProgramasAmbientalesRepository,
    crossinline argumentos: (R) -> List<Any?>
) {
    get {
        call.operacion007(Role.ADMINISTRADOR) { actor ->
            val estado = call.filtro007("estado")
            validar007(estado == null || estado in programa.estados)
            val fecha = call.fecha007("antesDeActualizacion")
            val id = call.filtro007("antesDeId")?.let(::positivo007)
            validar007((fecha == null) == (id == null))
            call.respond(repo.gestion(programa, actor, estado, fecha, id, call.limite007()))
        }
    }
    get("/{id}") {
        call.operacion007(Role.ADMINISTRADOR) { call.respond(repo.detalleGestion(programa, it, call.id007())) }
    }
    get("/{id}/auditoria") {
        call.operacion007(Role.ADMINISTRADOR) {
            val antes = call.filtro007("antesDeRevision")?.let(::positivo007)
            call.respond(repo.auditoria(programa, it, call.id007(), antes, call.limite007()))
        }
    }
    post {
        call.operacion007(Role.ADMINISTRADOR) {
            val solicitud = call.receive<AltaPrograma<R>>()
            val resultado = repo.mutar(programa, it, OperacionPrograma.CREAR,
                argumentos(solicitud.datos) + uuid007(solicitud.claveIdempotencia))
            call.respond(if (resultado.aplicado) HttpStatusCode.Created else HttpStatusCode.OK, resultado)
        }
    }
    put("/{id}") {
        call.operacion007(Role.ADMINISTRADOR) {
            val solicitud = call.receive<EdicionPrograma<R>>()
            validar007(solicitud.revisionEsperada > 0)
            call.respond(repo.mutar(programa, it, OperacionPrograma.EDITAR,
                listOf(call.id007(), solicitud.revisionEsperada) + argumentos(solicitud.datos)))
        }
    }
    put("/{id}/publicar") {
        call.operacion007(Role.ADMINISTRADOR) {
            val revision = call.revisionPrograma()
            call.respond(repo.mutar(programa, it, OperacionPrograma.PUBLICAR, listOf(call.id007(), revision)))
        }
    }
    put("/{id}/cancelar") {
        call.operacion007(Role.ADMINISTRADOR) {
            val solicitud = call.receive<CancelacionPrograma>()
            validar007(solicitud.revisionEsperada > 0 && solicitud.motivo.isNotBlank())
            call.respond(repo.mutar(programa, it, OperacionPrograma.CANCELAR,
                listOf(call.id007(), solicitud.revisionEsperada, solicitud.motivo,
                    solicitud.fechaFinAvisoCancelacion?.let(::parsearFecha007))))
        }
    }
    put("/{id}/anuncio") {
        call.operacion007(Role.ADMINISTRADOR) {
            val solicitud = call.receive<VinculoPrograma>()
            validar007(solicitud.revisionEsperada > 0 && solicitud.idAnuncio > 0)
            call.respond(repo.mutar(programa, it, OperacionPrograma.VINCULAR,
                listOf(call.id007(), solicitud.revisionEsperada, solicitud.idAnuncio)))
        }
    }
}

private fun Route.centros(repo: ProgramasAmbientalesRepository, rol: Role) {
    get("/{id}/centros") {
        call.operacion007(rol) { call.respond(repo.centros(it, call.id007())) }
    }
}

private fun Route.consultasPorCentro(repo: ProgramasAmbientalesRepository, rol: Role) {
    get("/por-centro") {
        call.operacion007(rol) { call.campanasPorCentro(repo, it) }
    }
    get("/{id}/elegibilidad-donacion") {
        call.operacion007(rol) {
            val centro = positivo007(call.filtro007("idCentro"))
            call.respond(repo.elegibilidad(it, call.id007(), centro))
        }
    }
}

private suspend fun ApplicationCall.campanasPorCentro(repo: ProgramasAmbientalesRepository, s: SesionNotificaciones) {
    val centro = positivo007(filtro007("idCentro"))
    val (inicio, id) = cursorVisible()
    respond(repo.porCentro(s, centro, inicio, id, limite007()))
}

private fun ApplicationCall.cursorVisible(): Pair<OffsetDateTime?, Long?> {
    val inicio = fecha007("despuesDeInicio")
    val id = filtro007("despuesDeId")?.let(::positivo007)
    validar007((inicio == null) == (id == null))
    return inicio to id
}

private suspend fun ApplicationCall.cambiarCentro(repo: ProgramasAmbientalesRepository, asignar: Boolean) {
    operacion007(Role.ADMINISTRADOR) {
        val revision = revisionPrograma()
        val centro = positivo007(parameters["idCentro"])
        respond(repo.cambiarCentro(it, id007(), revision, centro, asignar))
    }
}

private suspend fun ApplicationCall.revisionPrograma(): Long =
    receive<RevisionPrograma>().revisionEsperada.also { validar007(it > 0) }
