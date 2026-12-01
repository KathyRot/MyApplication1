package com.ecosuma.routes

import com.ecosuma.data.BeneficioRepository
import com.ecosuma.models.Role
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import java.math.BigDecimal
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal data class SolicitarCanjeRequest(val idBeneficio: Long, val claveIdempotencia: String)

@Serializable
internal data class CrearBeneficioRequest(
    val nombre: String, val descripcion: String? = null, val puntosRequeridos: JsonPrimitive, val stockInicial: Int
)

@Serializable
internal data class EditarBeneficioRequest(
    val nombre: String, val descripcion: String? = null, val puntosRequeridos: JsonPrimitive, val motivo: String
)

@Serializable
internal data class MotivoRequest(val motivo: String)

@Serializable
internal data class AjustarStockRequest(val variacion: Int, val motivo: String)

fun Route.beneficioRoutes() {
    val repo = BeneficioRepository()

    authenticate("auth-jwt") {
        route("/api/beneficios") {
            get {
                call.operacionWeb(Role.CIUDADANO) { listarBeneficios(repo, it) }
            }
            get("/{id}") {
                call.operacionWeb(Role.CIUDADANO) { respond(repo.buscarBeneficio(it, idRuta())) }
            }
        }
        route("/api/canjes") {
            post {
                call.operacionWeb(Role.CIUDADANO) { actor ->
                    val datos = receive<SolicitarCanjeRequest>()
                    if (datos.idBeneficio <= 0) entradaInvalida("ID de beneficio inválido")
                    respond(repo.solicitar(actor, datos.idBeneficio, claveCanje(datos.claveIdempotencia)))
                }
            }
            get("/historial") {
                call.operacionWeb(Role.CIUDADANO) { historial(repo, it, it) }
            }
            get("/{id}") {
                call.operacionWeb(Role.CIUDADANO) { detalle(repo, it) }
            }
            put("/{id}/cancelar") {
                call.operacionWeb(Role.CIUDADANO) { cancelar(repo, it) }
            }
        }
    }

    authenticate("auth-web-jwt") {
        route("/api/web/admin/beneficios") {
            get {
                call.operacionWeb(Role.ADMINISTRADOR) { listarBeneficios(repo, it) }
            }
            get("/{id}") {
                call.operacionWeb(Role.ADMINISTRADOR) { respond(repo.buscarBeneficio(it, idRuta())) }
            }
            post {
                call.operacionWeb(Role.ADMINISTRADOR) { actor ->
                    val datos = receive<CrearBeneficioRequest>()
                    respond(HttpStatusCode.Created, repo.crear(
                        actor, datos.nombre, datos.descripcion, costoBeneficio(datos.puntosRequeridos), datos.stockInicial
                    ))
                }
            }
            put("/{id}") {
                call.operacionWeb(Role.ADMINISTRADOR) { actor ->
                    val id = idRuta()
                    val datos = receive<EditarBeneficioRequest>()
                    respond(repo.editar(actor, id, datos.nombre, datos.descripcion,
                        costoBeneficio(datos.puntosRequeridos), motivoRequerido(datos.motivo)))
                }
            }
            put("/{id}/desactivar") {
                call.operacionWeb(Role.ADMINISTRADOR) { actor ->
                    val id = idRuta()
                    respond(repo.desactivar(actor, id, motivoRequerido(receive<MotivoRequest>().motivo)))
                }
            }
            put("/{id}/stock") {
                call.operacionWeb(Role.ADMINISTRADOR) { actor ->
                    val id = idRuta()
                    val datos = receive<AjustarStockRequest>()
                    respond(repo.ajustarStock(actor, id, datos.variacion, motivoRequerido(datos.motivo)))
                }
            }
        }
        route("/api/web/admin/canjes") {
            get {
                call.operacionWeb(Role.ADMINISTRADOR) { actor ->
                    val usuario = idPositivo(request.queryParameters["idUsuario"])
                        ?: entradaInvalida("Indica idUsuario")
                    historial(repo, actor, usuario)
                }
            }
            get("/{id}") {
                call.operacionWeb(Role.ADMINISTRADOR) { detalle(repo, it) }
            }
            put("/{id}/confirmar") {
                call.operacionWeb(Role.ADMINISTRADOR) { respond(repo.confirmar(it, idRuta())) }
            }
            put("/{id}/cancelar") {
                call.operacionWeb(Role.ADMINISTRADOR) { cancelar(repo, it) }
            }
        }
    }
}

internal suspend fun ApplicationCall.listarBeneficios(
    repo: BeneficioRepository, actor: Long, soloDisponibles: Boolean = false
) {
    val query = request.queryParameters
    val disponibles = query["soloDisponibles"]?.let {
        it.toBooleanStrictOrNull() ?: entradaInvalida("Filtro soloDisponibles inválido")
    } ?: false
    respond(repo.obtenerBeneficios(actor, soloDisponibles || disponibles,
        idPositivo(query["despuesDeId"]), limite(query["limite"])))
}

private suspend fun ApplicationCall.historial(repo: BeneficioRepository, actor: Long, usuario: Long) {
    val query = request.queryParameters
    val estado = query["estado"]
    if (estado != null && estado !in setOf("PENDIENTE", "CONFIRMADO", "CANCELADO")) {
        entradaInvalida("Estado de canje inválido")
    }
    val antesFecha = fecha(query["antesDeFecha"])
    val antesId = idPositivo(query["antesDeId"])
    if ((antesFecha == null) != (antesId == null)) entradaInvalida("Envía ambos campos del cursor")
    respond(repo.obtenerHistorialCanjes(actor, usuario, estado, antesFecha, antesId, limite(query["limite"])))
}

private suspend fun ApplicationCall.detalle(repo: BeneficioRepository, actor: Long) {
    val canje = repo.buscarCanje(actor, idRuta())
    if (canje == null) errorWeb(HttpStatusCode.NotFound, "Canje no encontrado") else respond(canje)
}

private suspend fun ApplicationCall.cancelar(repo: BeneficioRepository, actor: Long) {
    val id = idRuta()
    respond(repo.cancelar(actor, id, motivoRequerido(receive<MotivoRequest>().motivo)))
}

private fun ApplicationCall.idRuta(): Long = idPositivo(parameters["id"]) ?: entradaInvalida("Falta el ID")

private fun limite(valor: String?): Int =
    if (valor == null) 100 else valor.toIntOrNull()?.takeIf { it in 1..100 }
        ?: entradaInvalida("El límite debe estar entre 1 y 100")

internal fun motivoRequerido(valor: String): String =
    valor.trim().takeIf { it.isNotBlank() } ?: entradaInvalida("Indica un motivo")

internal fun costoBeneficio(valor: JsonPrimitive): BigDecimal =
    cantidadEntrega(valor)?.takeIf { it.stripTrailingZeros().scale() <= 2 }
        ?: entradaInvalida("Indica un costo positivo con hasta dos decimales")

internal fun claveCanje(valor: String): UUID {
    val uuid = try {
        UUID.fromString(valor)
    } catch (_: IllegalArgumentException) {
        entradaInvalida("Clave de idempotencia UUID inválida")
    }
    if (!uuid.toString().equals(valor, ignoreCase = true)) entradaInvalida("Clave de idempotencia UUID inválida")
    return uuid
}
