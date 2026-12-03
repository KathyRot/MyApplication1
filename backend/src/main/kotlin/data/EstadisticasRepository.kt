package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.models.*
import com.ecosuma.notifications.*
import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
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

internal fun <T> Connection.estadisticaLectura(bloque: () -> T): T {
    transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ
    isReadOnly = true
    return transaccion007(bloque)
}

internal class EstadisticasRepository(private val conectar: () -> Connection = DatabaseFactory::getConnection) {
    fun disponible(): Boolean = conectar().use { c ->
        c.consultar007("""
            SELECT to_regprocedure('public.resumen_catalogos_011(bigint)') IS NOT NULL
              AND to_regprocedure('public.listar_reciclaje_unidad_desconocida_011a(bigint,timestamp with time zone,timestamp with time zone,text,bigint,bigint,bigint,text,text,text,bigint,integer)') IS NOT NULL
              AND EXISTS (SELECT FROM pg_catalog.pg_attribute
                 WHERE attrelid = to_regclass('public.registros_reciclaje')
                   AND attname = 'unidad_medida_registro' AND NOT attisdropped)
            """.trimIndent()) { it.getBoolean(1) }.single()
    }

    suspend fun <T> leer(sesion: SesionNotificaciones, rol: Role, bloque: ConsultasEstadisticas.() -> T): T =
        conexion007(conectar) { c ->
            c.estadisticaLectura {
                // REPEATABLE READ READ ONLY admite SELECT, sin bloqueos de fila.
                val vigente = c.consultar007("""
                    SELECT version_token FROM public.usuarios WHERE id_usuario = ? AND activo AND rol = ?
                    """.trimIndent(), sesion.usuario, rol.name) { it.getLong(1) }.singleOrNull()
                if (vigente != sesion.version) throw SQLException("Sesión obsoleta", "P0701")
                ConsultasEstadisticas(c, sesion.usuario).bloque()
            }
        }
}

internal class ConsultasEstadisticas(private val c: Connection, private val actor: Long) {
    fun periodo(f: FiltrosEstadisticos, seisMeses: Boolean = false): PeriodoEstadistico {
        val civil = f.civiles
        return when {
            civil != null -> c.consultar007("SELECT * FROM public.limites_reporte_011(?::date, ?::date)",
                civil.inicio, civil.fin, mapear = ::mapearPeriodo).single()
            seisMeses && f.periodo.desde == null -> c.consultar007(
                "SELECT * FROM public.limites_ultimos_seis_meses_011(transaction_timestamp())", mapear = ::mapearPeriodo).single()
            else -> f.periodo
        }
    }

    fun reciclaje(p: PeriodoEstadistico, f: FiltrosEstadisticos, eje: String, dimension: String) =
        c.consultar007("SELECT * FROM public.reportar_reciclaje_011(?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?)",
            actor, p.desde, p.hasta, eje, dimension, f.centro, f.material, f.filtroColonia, f.colonia, f.estado) { it.reciclaje() }

    fun donaciones(p: PeriodoEstadistico, f: FiltrosEstadisticos, eje: String, dimension: String) =
        c.consultar007("SELECT * FROM public.reportar_donaciones_011(?, ?, ?, ?, ?, NULL, ?, ?, ?, ?)",
            actor, p.desde, p.hasta, eje, dimension, f.centro, f.tipo, f.campana, f.estado) { it.donaciones() }

    fun puntos(p: PeriodoEstadistico) =
        c.consultar007("SELECT * FROM public.resumen_ecopuntos_011(?, ?, ?, NULL)",
            actor, p.desde, p.hasta) { it.ecoPuntos() }

    fun canjes(p: PeriodoEstadistico, f: FiltrosEstadisticos, eje: String, porBeneficio: Boolean) =
        c.consultar007("SELECT * FROM public.reportar_canjes_011(?, ?, ?, ?, NULL, ?, ?, ?)",
            actor, p.desde, p.hasta, eje, f.beneficio, f.estado, porBeneficio) { it.canjes() }

    fun catalogos() = c.consultar007("SELECT * FROM public.resumen_catalogos_011(?)", actor) { it.catalogos() }

    fun materiales(centro: Long?) =
        c.consultar007("SELECT * FROM public.listar_materiales_acopio_011(?, ?)", actor, centro) { it.materiales() }

    fun campanas(centro: Long?) =
        c.consultar007("SELECT * FROM public.listar_campanas_acopio_011(?, ?)", actor, centro) { it.campanas() }

    fun publicaciones(p: PeriodoEstadistico, f: FiltrosEstadisticos, dominio: String, eje: String) =
        c.consultar007("SELECT * FROM public.reportar_publicaciones_011(?, ?, ?, ?, ?, ?, ?, ?)",
            actor, dominio, p.desde, p.hasta, eje, f.centro, f.estado, f.campana) { it.publicaciones() }

    fun serie(p: PeriodoEstadistico, f: FiltrosEstadisticos, dominio: String, grano: String, eje: String) =
        c.consultar007("SELECT * FROM public.serie_estadistica_011(?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?, ?)",
            actor, dominio, p.desde, p.hasta, grano, eje, f.centro, f.material, f.filtroColonia,
            f.colonia, f.tipo, f.campana, f.estado) { it.serie() }

    fun unidadDesconocida(p: PeriodoEstadistico, f: FiltrosEstadisticos, eje: String, antes: Long?, limite: Int) =
        c.consultar007("SELECT * FROM public.listar_reciclaje_unidad_desconocida_011a(?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?, ?)",
            actor, p.desde, p.hasta, eje, f.centro, f.material, f.filtroColonia, f.colonia, f.estado,
            antes, limite) { it.unidadDesconocida() }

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
