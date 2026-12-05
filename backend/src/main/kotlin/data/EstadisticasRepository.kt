package com.ecosuma.data

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.*
import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonUnquotedLiteral

internal data class PeriodoEstadistico(val desde: OffsetDateTime? = null, val hasta: OffsetDateTime? = null)
internal data class FechasCiviles(val inicio: LocalDate, val fin: LocalDate)
internal data class FiltrosEstadisticos(
    val periodo: PeriodoEstadistico = PeriodoEstadistico(),
    val civiles: FechasCiviles? = null,
    val centro: Long? = null,
    val material: Long? = null,
    val tipo: Long? = null,
    val campana: Long? = null,
    val beneficio: Long? = null,
    val estado: String? = null,
    val filtroColonia: String = "TODAS",
    val colonia: String? = null
)

internal class EstadisticasRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun disponible(): Boolean =
        jdbc.operacion("SELECT * FROM ecosuma_estadisticas.compatibilidad()") {
            it.getBoolean("unidad_historica") && it.getBoolean("estadisticas") && it.getBoolean("detalle_unidad_historica")
        }.single()

    suspend fun <T> leer(actor: ActorOperacion, bloque: ConsultasEstadisticas.() -> T): T =
        jdbc.run(JdbcPool.API, readOnlySnapshot = true) { conexion ->
            ConsultasEstadisticas(conexion, actor).bloque()
        }
}

internal class ConsultasEstadisticas(private val c: Connection, private val actor: ActorOperacion) {
    private fun <T> informe(sql: String, vararg args: Any?, convertir: (ResultSet) -> T): List<T> =
        c.filasOperacion(sql, actor.version, actor.id, *args, convertir = convertir)

    fun periodo(f: FiltrosEstadisticos, seisMeses: Boolean = false): PeriodoEstadistico {
        val civil = f.civiles
        return when {
            civil != null -> c.filasOperacion("SELECT * FROM ecosuma_estadisticas.limites_reporte_011(?::date, ?::date)",
                civil.inicio, civil.fin, convertir = ::mapearPeriodo).single()
            seisMeses && f.periodo.desde == null -> c.filasOperacion(
                "SELECT * FROM ecosuma_estadisticas.limites_ultimos_seis_meses_011(transaction_timestamp())",
                convertir = ::mapearPeriodo).single()
            else -> f.periodo
        }
    }

    fun meses(p: PeriodoEstadistico): List<String> =
        c.filasOperacion("""
            SELECT to_char(periodo_inicio AT TIME ZONE 'America/Mexico_City', 'YYYY-MM') AS mes
            FROM ecosuma_estadisticas.periodos_estadisticos_011(?, ?, 'MES')
            ORDER BY periodo_inicio
            """.trimIndent(), p.desde, p.hasta) { it.getString("mes") }

    fun reciclaje(p: PeriodoEstadistico, f: FiltrosEstadisticos, eje: String, dimension: String) =
        informe("""
            SELECT * FROM ecosuma_estadisticas.reportar_reciclaje_011(
                ?, ?, ?::timestamptz, ?::timestamptz, ?, ?, ?::bigint, ?::bigint, ?, ?::text, ?::text)
            """.trimIndent(), p.desde, p.hasta, eje, dimension, f.centro, f.material, f.filtroColonia, f.colonia, f.estado) {
            it.reciclaje()
        }

    fun donaciones(p: PeriodoEstadistico, f: FiltrosEstadisticos, eje: String, dimension: String) =
        informe("""
            SELECT * FROM ecosuma_estadisticas.reportar_donaciones_011(
                ?, ?, ?::timestamptz, ?::timestamptz, ?, ?, ?::bigint, ?::bigint, ?::bigint, ?::text)
            """.trimIndent(), p.desde, p.hasta, eje, dimension, f.centro, f.tipo, f.campana, f.estado) { it.donaciones() }

    fun puntos(p: PeriodoEstadistico) =
        informe("SELECT * FROM ecosuma_estadisticas.resumen_ecopuntos_011(?, ?, ?, ?)",
            p.desde, p.hasta) { it.ecoPuntos() }

    fun canjes(p: PeriodoEstadistico, f: FiltrosEstadisticos, eje: String, porBeneficio: Boolean) =
        informe("""
            SELECT * FROM ecosuma_estadisticas.reportar_canjes_011(
                ?, ?, ?::timestamptz, ?::timestamptz, ?, ?::bigint, ?::text, ?)
            """.trimIndent(), p.desde, p.hasta, eje, f.beneficio, f.estado, porBeneficio) { it.canjes() }

    fun catalogos() = informe("SELECT * FROM ecosuma_estadisticas.resumen_catalogos_011(?, ?)") { it.catalogos() }

    fun materiales(centro: Long?) =
        informe("SELECT * FROM ecosuma_estadisticas.listar_materiales_acopio_011(?, ?, ?::bigint)", centro) { it.materiales() }

    fun campanas(centro: Long?) =
        informe("SELECT * FROM ecosuma_estadisticas.listar_campanas_acopio_011(?, ?, ?::bigint)", centro) { it.campanas() }

    fun publicaciones(p: PeriodoEstadistico, f: FiltrosEstadisticos, dominio: String, eje: String) =
        informe("""
            SELECT * FROM ecosuma_estadisticas.reportar_publicaciones_011(
                ?, ?, ?, ?::timestamptz, ?::timestamptz, ?, ?::bigint, ?::text, ?::bigint)
            """.trimIndent(), dominio, p.desde, p.hasta, eje, f.centro, f.estado, f.campana) { it.publicaciones() }

    fun serie(p: PeriodoEstadistico, f: FiltrosEstadisticos, dominio: String, grano: String, eje: String) =
        informe("""
            SELECT * FROM ecosuma_estadisticas.serie_estadistica_011(
                ?, ?, ?, ?, ?, ?, ?, ?::bigint, ?::bigint, ?, ?::text, ?::bigint, ?::bigint, ?::text)
            """.trimIndent(), dominio, p.desde, p.hasta, grano, eje, f.centro, f.material, f.filtroColonia,
            f.colonia, f.tipo, f.campana, f.estado) { it.serie() }

    fun unidadDesconocida(p: PeriodoEstadistico, f: FiltrosEstadisticos, eje: String, antes: Long?, limite: Int) =
        informe("""
            SELECT * FROM ecosuma_estadisticas.listar_reciclaje_unidad_desconocida_011a(
                ?, ?, ?::timestamptz, ?::timestamptz, ?, ?::bigint, ?::bigint, ?, ?::text, ?::text, ?::bigint, ?)
            """.trimIndent(), p.desde, p.hasta, eje, f.centro, f.material, f.filtroColonia, f.colonia, f.estado,
            antes, limite) { it.unidadDesconocida() }

    fun actividadLegada(p: PeriodoEstadistico): List<ActividadMensualDto> {
        val acumulados = meses(p).associateWith { ActividadMes() }
        val limite = 100
        var antes: Long? = null
        // La serie 011a no proyecta los puntos acreditados por fecha de registro.
        do {
            val filas = c.filasOperacion("""
                SELECT id_registro,
                    CASE WHEN fecha_registro >= ? AND fecha_registro < ?
                         THEN to_char(fecha_registro AT TIME ZONE 'America/Mexico_City', 'YYYY-MM') END AS mes,
                    cantidad, unidad_medida_registro, puntos_obtenidos
                FROM ecosuma_estadisticas.historial_reciclaje_propio(?, ?, NULL::bigint, 'VALIDADO', ?::bigint, ?)
                ORDER BY id_registro DESC
                """.trimIndent(), p.desde, p.hasta, actor.id, actor.version, antes, limite) {
                acumulados[it.getString("mes")]?.apply {
                    if (it.getString("unidad_medida_registro") == "kg") kg += it.getBigDecimal("cantidad")
                    puntos += it.getBigDecimal("puntos_obtenidos") ?: BigDecimal.ZERO
                    entregas++
                }
                it.getLong("id_registro")
            }
            antes = filas.lastOrNull()
        } while (filas.size == limite)
        return acumulados.map { (mes, datos) ->
            ActividadMensualDto(mes, datos.kg.numeroEstadistico(), datos.entregas, datos.puntos.numeroEstadistico())
        }
    }

    private class ActividadMes(
        var kg: BigDecimal = BigDecimal.ZERO, var puntos: BigDecimal = BigDecimal.ZERO, var entregas: Long = 0
    )

    fun dashboard(rol: Role): DashboardEstadisticas {
        val f = FiltrosEstadisticos()
        val p = periodo(f, seisMeses = true)
        val dimensiones = if (rol == Role.ACOPIO) "MATERIAL" else "TOTAL"
        val series = linkedMapOf(
            "RECICLAJE" to serie(p, f, "RECICLAJE", "MES", "REGISTRO"),
            "DONACIONES" to serie(p, f, "DONACIONES", "MES", "RECEPCION")
        )
        if (rol != Role.ACOPIO) {
            series["CANJES"] = serie(p, f, "CANJES", "MES", "CONFIRMACION")
            series["ECOPUNTOS"] = serie(p, f, "ECOPUNTOS", "MES", "MOVIMIENTO")
        }
        return DashboardEstadisticas(
            requireNotNull(p.desde).toString(), requireNotNull(p.hasta).toString(),
            reciclaje(p, f, "REGISTRO", dimensiones), donaciones(p, f, "RECEPCION", "TOTAL"), series,
            ecoPuntos = if (rol != Role.ACOPIO) puntos(p) else null,
            canjes = if (rol != Role.ACOPIO) canjes(p, f, "CONFIRMACION", true) else null,
            catalogos = if (rol == Role.ADMINISTRADOR) catalogos() else null,
            materiales = if (rol == Role.ACOPIO) materiales(null) else null,
            talleres = if (rol == Role.ADMINISTRADOR) publicaciones(p, f, "TALLERES", "PUBLICACION") else null,
            campanas = if (rol != Role.CIUDADANO) publicaciones(p, f, "CAMPANAS", "PUBLICACION") else null
        )
    }
}

@OptIn(ExperimentalSerializationApi::class)
internal fun BigDecimal.numeroEstadistico() = JsonUnquotedLiteral(toPlainString())

private fun ResultSet.decimalNullable(c: String) = getBigDecimal(c)?.numeroEstadistico()
private fun ResultSet.decimal(c: String) = requireNotNull(decimalNullable(c))
private fun ResultSet.instante(c: String) = getObject(c, OffsetDateTime::class.java)
private fun ResultSet.fecha(c: String) = instante(c)?.toString()
private fun ResultSet.fechaObligatoria(c: String) = requireNotNull(fecha(c))
private fun mapearPeriodo(r: ResultSet) = PeriodoEstadistico(r.instante("desde"), r.instante("hasta"))

private fun ResultSet.reciclaje() = ReciclajeEstadistica(
    getString("dimension"),
    getObject("id_centro", Long::class.javaObjectType),
    getObject("id_material", Long::class.javaObjectType),
    getString("material"),
    getString("unidad_catalogo"),
    getString("colonia_registro"),
    getObject("colonia_sin_dato", Boolean::class.javaObjectType),
    getString("etiqueta_colonia"),
    getLong("total"),
    getLong("pendientes"),
    getLong("validadas"),
    getLong("rechazadas"),
    getLong("validadas_sin_fecha"),
    getLong("participantes"),
    decimal("kg"),
    decimal("piezas"),
    getLong("validadas_sin_tarifa")
)

private fun ResultSet.donaciones() = DonacionesEstadistica(
    getString("dimension"),
    getObject("id_centro", Long::class.javaObjectType),
    getObject("id_tipo", Long::class.javaObjectType),
    getString("tipo"),
    getObject("id_campana", Long::class.javaObjectType),
    getString("unidad_historica"),
    getString("estado_grupo"),
    getLong("total"),
    getLong("pendientes"),
    getLong("confirmadas"),
    getLong("rechazadas"),
    getLong("canceladas"),
    decimal("kg_recibidos"),
    decimal("piezas_recibidas"),
    decimal("pares_recibidos"),
    decimal("kg_declarados"),
    decimal("piezas_declaradas"),
    decimal("pares_declarados")
)

private fun ResultSet.ecoPuntos() = EcoPuntosEstadistica(
    getString("ambito"),
    decimalNullable("disponibles"),
    decimal("acumulados"),
    decimal("utilizados_brutos"),
    decimal("utilizados_netos"),
    decimal("devueltos"),
    decimalNullable("variacion")
)

private fun ResultSet.canjes() = CanjesEstadistica(
    getObject("id_beneficio", Long::class.javaObjectType),
    getString("beneficio"),
    getLong("total"),
    getLong("pendientes"),
    getLong("confirmados"),
    getLong("cancelados"),
    getLong("pendientes_vencidos"),
    getLong("cancelados_por_vencimiento"),
    getLong("confirmados_sin_fecha")
)

private fun ResultSet.catalogos() = CatalogosEstadistica(
    getString("indicador"),
    getLong("valor")
)

private fun ResultSet.materiales() = MaterialesEstadistica(
    getLong("id_centro"),
    getBoolean("centro_activo"),
    getLong("id_material"),
    getString("material"),
    getString("unidad_catalogo")
)

private fun ResultSet.publicaciones() = PublicacionesEstadistica(
    getString("estado"),
    getString("vigencia"),
    getLong("total")
)

private fun ResultSet.campanas() = CampanasEstadistica(
    getLong("id_campana"),
    getString("titulo"),
    getLong("id_centro"),
    getBoolean("participacion_activa"),
    getString("estado"),
    getString("vigencia"),
    fecha("fecha_inicio"),
    fecha("fecha_fin")
)

private fun ResultSet.serie() = SerieEstadistica(
    fechaObligatoria("periodo_inicio"),
    fechaObligatoria("periodo_fin"),
    getString("indicador"),
    getString("unidad"),
    decimal("valor")
)

private fun ResultSet.unidadDesconocida() = UnidadDesconocidaEstadistica(
    getLong("id_registro"),
    getLong("id_material"),
    getString("estado"),
    fechaObligatoria("fecha_registro"),
    fecha("fecha_resolucion"),
    decimal("cantidad")
)
