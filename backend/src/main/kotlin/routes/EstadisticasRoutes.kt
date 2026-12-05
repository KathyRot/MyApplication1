package com.ecosuma.routes

import com.ecosuma.data.*
import com.ecosuma.models.Role
import com.ecosuma.notifications.Solicitud007Invalida
import com.ecosuma.notifications.validar007
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.*
import java.sql.SQLException
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeParseException

private enum class Dominio(val ejes: List<String>, val estados: Set<String> = emptySet(), val filtros: Set<String> = emptySet()) {
    RECICLAJE(listOf("REGISTRO", "RESOLUCION"), setOf("PENDIENTE", "VALIDADO", "RECHAZADO"),
        setOf("idCentro", "idMaterial", "filtroColonia", "colonia")),
    DONACIONES(listOf("REGISTRO", "RECEPCION"), setOf("PENDIENTE", "CONFIRMADA", "RECHAZADA", "CANCELADA"),
        setOf("idCentro", "idTipo", "idCampana")),
    ECOPUNTOS(listOf("MOVIMIENTO")),
    CANJES(listOf("SOLICITUD", "CONFIRMACION", "CANCELACION"), setOf("PENDIENTE", "CONFIRMADO", "CANCELADO")),
    TALLERES(listOf("CREACION", "PUBLICACION", "INICIO", "CANCELACION"), setOf("BORRADOR", "PUBLICADO", "CANCELADO")),
    CAMPANAS(listOf("CREACION", "PUBLICACION", "INICIO", "CANCELACION"), setOf("BORRADOR", "PUBLICADA", "CANCELADA"),
        setOf("idCentro", "idCampana")),
    CIUDADANOS(listOf("REGISTRO")), CENTROS(listOf("REGISTRO")), MATERIALES(listOf("REGISTRO")), BENEFICIOS(listOf("REGISTRO"))
}

private val dominiosCiudadanos = setOf(Dominio.RECICLAJE, Dominio.DONACIONES, Dominio.ECOPUNTOS, Dominio.CANJES)
private val dominiosAcopio = setOf(Dominio.RECICLAJE, Dominio.DONACIONES, Dominio.CAMPANAS)
private val parametrosPeriodo = setOf("desde", "hasta", "fechaInicio", "fechaFin")
private val dimensionesReciclaje = setOf("TOTAL", "CENTRO", "MATERIAL", "COLONIA", "COLONIA_MATERIAL")
private val dimensionesDonaciones = setOf("TOTAL", "CENTRO", "TIPO", "CAMPANA", "ESTADO")

internal fun Route.estadisticasRoutes(repo: EstadisticasRepository = EstadisticasRepository()) {
    authenticate("auth-jwt") {
        route("/api/estadisticas") { estadisticas(repo, Role.CIUDADANO) }
    }
    authenticate("auth-web-jwt") {
        route("/api/web/admin/estadisticas") { estadisticas(repo, Role.ADMINISTRADOR) }
        route("/api/web/acopio/estadisticas") { estadisticas(repo, Role.ACOPIO) }
    }
}

private fun Route.estadisticas(repo: EstadisticasRepository, rol: Role) {
    get("/dashboard") {
        call.leer(repo, rol) {
            call.exigirParametros(emptySet())
            dashboard(rol)
        }
    }
    get("/reciclaje") {
        call.leer(repo, rol) {
            val d = Dominio.RECICLAJE
            val f = call.filtros(d, rol, setOf("dimension"))
            val dimension = call.opcion("dimension", "TOTAL", dimensionesReciclaje)
            exigirAlcance(rol == Role.ADMINISTRADOR || dimension !in setOf("COLONIA", "COLONIA_MATERIAL"))
            val eje = call.eje(d)
            reciclaje(periodo(f), f, eje, dimension)
        }
    }
    get("/reciclaje/unidad-desconocida") {
        call.leer(repo, rol) {
            val d = Dominio.RECICLAJE
            val f = call.filtros(d, rol, setOf("antesId", "limite"))
            val limite = call.filtro007("limite")?.let {
                it.toIntOrNull()?.takeIf { n -> n in 1..200 } ?: throw Solicitud007Invalida()
            } ?: 100
            val eje = call.eje(d)
            val antes = call.idFiltro("antesId")
            unidadDesconocida(periodo(f), f, eje, antes, limite)
        }
    }
    get("/donaciones") {
        call.leer(repo, rol) {
            val d = Dominio.DONACIONES
            val f = call.filtros(d, rol, setOf("dimension"))
            val eje = call.eje(d)
            val dimension = call.opcion("dimension", "TOTAL", dimensionesDonaciones)
            donaciones(periodo(f), f, eje, dimension)
        }
    }
    get("/series") {
        call.leer(repo, rol) {
            val d = call.dominio()
            exigirAlcance(rol == Role.ADMINISTRADOR ||
                d in if (rol == Role.ACOPIO) dominiosAcopio else dominiosCiudadanos)
            val f = call.filtros(d, rol, setOf("dominio", "grano"))
            val eje = call.eje(d)
            val grano = call.opcion("grano", "MES", setOf("DIA", "SEMANA", "MES"))
            serie(periodo(f, seisMeses = true), f, d.name, grano, eje)
        }
    }
    if (rol != Role.ACOPIO) {
        get("/ecopuntos") {
            call.leer(repo, rol) {
                val f = call.filtros(Dominio.ECOPUNTOS, rol, admiteEje = false)
                puntos(periodo(f, seisMeses = true))
            }
        }
        get("/canjes") {
            call.leer(repo, rol) {
                val d = Dominio.CANJES
                val f = call.filtros(d, rol, setOf("idBeneficio", "porBeneficio"))
                val porBeneficio = call.opcion("porBeneficio", "false", setOf("true", "false")).toBooleanStrict()
                val eje = call.eje(d)
                canjes(periodo(f), f, eje, porBeneficio)
            }
        }
    }
    if (rol == Role.ADMINISTRADOR) {
        get("/catalogos") {
            call.leer(repo, rol) {
                call.exigirParametros(emptySet())
                catalogos()
            }
        }
    }
    if (rol != Role.CIUDADANO) {
        get("/publicaciones") {
            call.leer(repo, rol) {
                val d = call.dominio()
                validar007(d in setOf(Dominio.CAMPANAS, Dominio.TALLERES))
                exigirAlcance(rol == Role.ADMINISTRADOR || d == Dominio.CAMPANAS)
                val f = call.filtros(d, rol, setOf("dominio"))
                val eje = call.eje(d)
                publicaciones(periodo(f), f, d.name, eje)
            }
        }
        get("/materiales-centro") {
            call.leer(repo, rol) { materiales(call.centroConsulta(rol)) }
        }
        get("/campanas-centro") {
            call.leer(repo, rol) { campanas(call.centroConsulta(rol)) }
        }
    }
}

private suspend inline fun <reified T : Any> ApplicationCall.leer(
    repo: EstadisticasRepository, rol: Role, crossinline bloque: ConsultasEstadisticas.() -> T
) = operacion007(rol) { s -> respond(repo.leer(ActorOperacion(s.usuario, s.version)) { bloque() }) }

private fun ApplicationCall.exigirParametros(admitidos: Set<String>) {
    // Estos filtros nunca deciden la identidad autenticada.
    exigirAlcance(request.queryParameters["idCiudadano"] == null)
    validar007(request.queryParameters.names().all { it in admitidos })
}

private fun ApplicationCall.filtros(
    d: Dominio, rol: Role, extras: Set<String> = emptySet(), admiteEje: Boolean = true
): FiltrosEstadisticos {
    val admitidos = parametrosPeriodo + extras + d.filtros +
        (if (admiteEje) setOf("eje") else emptySet()) + (if (d.estados.isNotEmpty()) setOf("estado") else emptySet())
    exigirParametros(admitidos)
    val desde = fecha007("desde")
    val hasta = fecha007("hasta")
    val inicio = filtro007("fechaInicio")?.let(::fechaCivil)
    val fin = filtro007("fechaFin")?.let(::fechaCivil)
    validar007((desde == null) == (hasta == null) && (inicio == null) == (fin == null))
    validar007(desde == null || inicio == null)
    if (desde != null && hasta != null) {
        validar007(hasta.isAfter(desde) && Duration.between(desde, hasta) <= Duration.ofHours(87864))
    }
    if (inicio != null && fin != null) {
        validar007(!fin.isBefore(inicio) && fin.toEpochDay() - inicio.toEpochDay() < 3660)
    }
    val centro = idFiltro("idCentro")
    exigirAlcance(rol != Role.CIUDADANO || centro == null)
    val estado = filtro007("estado")
    validar007(estado == null || estado in d.estados)
    val filtroColonia = opcion("filtroColonia", "TODAS", setOf("TODAS", "SIN_DATO", "EXACTA"))
    val colonia = filtro007("colonia")
    exigirAlcance(rol == Role.ADMINISTRADOR || filtroColonia == "TODAS")
    validar007((filtroColonia == "EXACTA") == (colonia != null))
    return FiltrosEstadisticos(PeriodoEstadistico(desde, hasta),
        inicio?.let { FechasCiviles(it, requireNotNull(fin)) }, centro, idFiltro("idMaterial"),
        idFiltro("idTipo"), idFiltro("idCampana"), idFiltro("idBeneficio"), estado, filtroColonia, colonia)
}

private fun ApplicationCall.centroConsulta(rol: Role): Long? {
    exigirParametros(setOf("idCentro"))
    return idFiltro("idCentro").also { validar007(rol != Role.ADMINISTRADOR || it != null) }
}

private fun ApplicationCall.idFiltro(nombre: String): Long? = filtro007(nombre)?.let(::positivo007)
private fun ApplicationCall.eje(d: Dominio) = opcion("eje", d.ejes.first(), d.ejes.toSet())
private fun ApplicationCall.opcion(nombre: String, defecto: String, valores: Set<String>) =
    (filtro007(nombre) ?: defecto).also { validar007(it in valores) }
private fun ApplicationCall.dominio() =
    Dominio.entries.firstOrNull { it.name == filtro007("dominio") } ?: throw Solicitud007Invalida()

private fun fechaCivil(valor: String): LocalDate {
    val fecha = try { LocalDate.parse(valor) } catch (_: DateTimeParseException) { throw Solicitud007Invalida() }
    validar007(fecha.year in 1..9999)
    return fecha
}

private fun exigirAlcance(condicion: Boolean) {
    if (!condicion) throw SQLException("Consulta estadística fuera de ámbito", "42501")
}
