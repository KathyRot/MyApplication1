package com.ecosuma.data

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.*
import com.ecosuma.notifications.SesionNotificaciones
import java.math.BigDecimal
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.postgresql.util.PSQLException

internal data class FiltrosDonacion(
    val estado: EstadoDonacion?, val centro: Long?, val tipo: Long?, val campana: Long?,
    val desde: OffsetDateTime?, val hasta: OffsetDateTime?, val antesDeFecha: OffsetDateTime?,
    val antesDeId: Long?, val limite: Int
)

internal enum class ResolucionDonacion(val funcion: String, val rol: Role) {
    CONFIRMAR("confirmar_donacion", Role.ACOPIO),
    RECHAZAR("rechazar_donacion", Role.ACOPIO),
    CANCELAR("cancelar_donacion", Role.CIUDADANO)
}

internal class ConflictoDonacion(val respuesta: ConflictoDonacionDto) : RuntimeException(respuesta.codigo)
private class FalloAvisoDonacion : IllegalStateException("Falló la persistencia del aviso de donación")

private val motivosCampana = setOf("CAMPANA_INEXISTENTE", "CAMPANA_NO_PUBLICADA", "DONACIONES_NO_HABILITADAS",
    "PARTICIPACION_INACTIVA", "CENTRO_INACTIVO", "CENTRO_NO_PARTICIPANTE", "CAMPANA_FUERA_DE_VIGENCIA")

internal class DonacionRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun tipos(s: SesionNotificaciones, incluirInactivos: Boolean) =
        operar(s, "SELECT * FROM ecosuma_operacion.listar_tipos_donacion(?, ?, ?) ORDER BY codigo",
            incluirInactivos, convertir = ::tipo)

    suspend fun crearTipo(s: SesionNotificaciones, codigo: String, nombre: String, unidad: UnidadDonacion) =
        cambiarTipo(s, "SELECT (m.tipo).*, m.aplicado FROM ecosuma_operacion.crear_tipo_donacion(?, ?, ?, ?, ?) m",
            codigo, nombre, unidad.name)

    suspend fun editarTipo(s: SesionNotificaciones, id: Long, revision: Long, nombre: String, unidad: UnidadDonacion) =
        cambiarTipo(s, "SELECT (m.tipo).*, m.aplicado FROM ecosuma_operacion.editar_tipo_donacion(?, ?, ?, ?, ?, ?) m",
            id, revision, nombre, unidad.name)

    suspend fun desactivarTipo(s: SesionNotificaciones, id: Long, revision: Long) =
        cambiarTipo(s, "SELECT (m.tipo).*, m.aplicado FROM ecosuma_operacion.desactivar_tipo_donacion(?, ?, ?, ?) m",
            id, revision)

    private suspend fun cambiarTipo(s: SesionNotificaciones, sql: String, vararg datos: Any) =
        operar(s, sql, *datos, escritura = true) { CambioTipoDonacionDto(tipo(it), it.getBoolean("aplicado")) }.single()

    suspend fun registrar(s: SesionNotificaciones, rol: Role, ciudadano: Long, datos: AltaDonacionRequest,
                          cantidad: BigDecimal, clave: UUID) =
        operar(s, """
            SELECT (m.donacion).*, m.aplicado
            FROM ecosuma_operacion.registrar_donacion(?, ?, ?, ?, ?, ?::bigint, ?, ?, ?) m
            """.trimIndent(), ciudadano, datos.idTipoDonacion, datos.idCentro, datos.idCampana,
            datos.descripcion, cantidad, clave, escritura = true) {
            CambioDonacionDto(donacion(it, rol), it.getBoolean("aplicado"))
        }.single()

    suspend fun detalle(s: SesionNotificaciones, rol: Role, id: Long) =
        if (rol == Role.CIUDADANO) {
            historialPropio(s, id, null, null, null, 1)
                .singleOrNull() ?: throw SQLException("Donación no encontrada", "P0002")
        } else {
            operar(s, "SELECT * FROM ecosuma_operacion.obtener_donacion(?, ?, ?)", id) { donacion(it, rol) }.single()
        }

    suspend fun listar(s: SesionNotificaciones, rol: Role, f: FiltrosDonacion) =
        if (rol == Role.CIUDADANO && listOf(f.centro, f.tipo, f.campana, f.desde, f.hasta).all { it == null }) {
            historialPropio(s, null, f.estado, f.antesDeFecha, f.antesDeId, f.limite)
        } else {
            // Estos filtros del listado HTTP solo existen en la fachada operativa.
            operar(s, """
                SELECT * FROM ecosuma_operacion.listar_donaciones(?, ?, ?::text, ?::bigint, ?::bigint, ?::bigint,
                    ?::timestamptz, ?::timestamptz, ?::timestamptz, ?::bigint, ?)
                ORDER BY fecha_registro DESC, id_donacion DESC
                """.trimIndent(), f.estado?.name, f.centro, f.tipo, f.campana, f.desde, f.hasta,
                f.antesDeFecha, f.antesDeId, f.limite) { donacion(it, rol) }
        }

    private suspend fun historialPropio(
        s: SesionNotificaciones, id: Long?, estado: EstadoDonacion?, antesFecha: OffsetDateTime?, antesId: Long?, limite: Int
    ) =
        jdbc.operacion("""
            SELECT * FROM ecosuma_estadisticas.historial_donaciones_propio(
                ?, ?, ?::bigint, ?::text, ?::timestamptz, ?::bigint, ?)
            """.trimIndent(), s.usuario, s.version, id, estado?.name, antesFecha, antesId, limite) {
            donacion(it, Role.CIUDADANO)
        }

    suspend fun resolver(s: SesionNotificaciones, id: Long, operacion: ResolucionDonacion, motivo: String? = null): CambioDonacionDto {
        val confirmar = operacion == ResolucionDonacion.CONFIRMAR
        val argumentos = if (confirmar) arrayOf<Any?>(id) else arrayOf<Any?>(id, motivo)
        val parametros = if (confirmar) "?, ?, ?" else "?, ?, ?, ?::text"
        return operar(s, """
            SELECT (m.donacion).*, m.aplicado
            FROM ecosuma_operacion.${operacion.funcion}($parametros) m
            """.trimIndent(), *argumentos, escritura = true) {
            CambioDonacionDto(donacion(it, operacion.rol), it.getBoolean("aplicado"))
        }.single()
    }

    private suspend fun <T> operar(
        s: SesionNotificaciones, sql: String, vararg datos: Any?,
        escritura: Boolean = false, convertir: (ResultSet) -> T
    ): List<T> {
        for (intento in 1..3) {
            try {
                return jdbc.run(JdbcPool.API, transaction = escritura) { conexion ->
                    try {
                        conexion.filasOperacion(sql, s.version, s.usuario, *datos, convertir = convertir)
                    } catch (error: SQLException) {
                        // Proyectar solo los campos estructurados permitidos antes de que JDBC descarte el detalle.
                        throw error.comoConflictoDonacion()
                    }
                }
            } catch (error: SQLException) {
                // SecurityJdbc ya reintenta abortos por serialización e interbloqueo.
                if (!escritura || intento == 3 || error.sqlState != "55P03") throw error
                delay(25L * intento)
            }
        }
        error("Reintentos JDBC agotados")
    }
}

private fun SQLException.comoConflictoDonacion(): Exception {
    val errorServidor = (this as? PSQLException)?.serverErrorMessage
    // Los fallos internos al encolar el aviso no representan errores del recurso HTTP.
    if (sqlState !in setOf("55P03", "40P01", "40001") &&
        errorServidor?.where?.contains("crear_notificacion(bigint,text,") == true) {
        return FalloAvisoDonacion()
    }
    val mensaje = when (sqlState) {
        "P1001" -> "Campaña o centro no elegible"
        "P1002" -> "La clave de registro ya se usó con otros datos o registrador"
        "P1003" -> "La donación ya fue resuelta"
        "P1004" -> "Tipo de donación o centro no disponible"
        "P1005" -> "El historial no admite el cambio"
        "P1006" -> "La revisión del tipo de donación cambió"
        else -> return this
    }
    val detalle = errorServidor?.detail
    val campos = detalle?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
    fun campo(nombre: String) = runCatching { campos?.get(nombre)?.jsonPrimitive?.content }.getOrNull()
    // Solo reenviar categorías de la 009 o un estado de la 010 ya autorizado por SQL.
    val motivo = if (sqlState == "P1001") campo("motivo")?.takeIf { it in motivosCampana } else null
    val estado = if (sqlState == "P1003") EstadoDonacion.entries.firstOrNull { it.name == campo("estado") } else null
    return ConflictoDonacion(ConflictoDonacionDto(success = false, message = mensaje, codigo = sqlState, estado = estado, motivo = motivo))
}

private fun tipo(r: ResultSet) = TipoDonacionDto(
    r.getLong("id_tipo_donacion"), r.getString("codigo"), r.getString("nombre"),
    UnidadDonacion.valueOf(r.getString("unidad_medida")), r.getBoolean("activo"), r.getLong("revision"),
    requireNotNull(r.fecha("fecha_creacion")), requireNotNull(r.fecha("fecha_actualizacion")), r.fecha("fecha_desactivacion")
)

private fun donacion(r: ResultSet, rol: Role) = DonacionDto(
    r.getLong("id_donacion"), r.getLong("id_ciudadano"), r.getLong("id_tipo_donacion"), r.getLong("id_centro"),
    r.getObject("id_campana", Long::class.javaObjectType), r.getString("descripcion"),
    JsonPrimitive(r.getBigDecimal("cantidad")), UnidadDonacion.valueOf(r.getString("unidad_medida")),
    EstadoDonacion.valueOf(r.getString("estado")), requireNotNull(r.fecha("fecha_registro")),
    r.fecha("fecha_resolucion"), r.getString("motivo_resolucion"),
    if (rol == Role.CIUDADANO) null else r.getLong("id_usuario_registro"),
    if (rol == Role.CIUDADANO) null else r.getObject("id_usuario_resolucion", Long::class.javaObjectType)
)

private fun ResultSet.fecha(columna: String) = getObject(columna, OffsetDateTime::class.java)?.toString()
