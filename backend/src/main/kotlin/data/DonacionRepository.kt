package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.models.*
import com.ecosuma.notifications.*
import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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

internal enum class ResolucionDonacion(val funcion: String, val rol: Role, val evento: TipoNotificacion?) {
    CONFIRMAR("confirmar_donacion", Role.ACOPIO, TipoNotificacion.DONACION_CONFIRMADA),
    RECHAZAR("rechazar_donacion", Role.ACOPIO, TipoNotificacion.DONACION_RECHAZADA),
    CANCELAR("cancelar_donacion", Role.CIUDADANO, null)
}

internal class ConflictoDonacion(val respuesta: ConflictoDonacionDto) : RuntimeException(respuesta.codigo)
internal class FalloAvisoDonacion(sqlState: String?) : IllegalStateException("Falló la persistencia del aviso de donación ($sqlState)")

private val estadosTransitorios = setOf("55P03", "40P01", "40001")
private val motivosCampana = setOf("CAMPANA_INEXISTENTE", "CAMPANA_NO_PUBLICADA", "DONACIONES_NO_HABILITADAS",
    "PARTICIPACION_INACTIVA", "CENTRO_INACTIVO", "CENTRO_NO_PARTICIPANTE", "CAMPANA_FUERA_DE_VIGENCIA")

internal class DonacionRepository(private val conectar: () -> Connection = DatabaseFactory::getConnection) {
    suspend fun tipos(s: SesionNotificaciones, rol: Role, incluirInactivos: Boolean) = transaccion(s, rol) { c ->
        c.consultar007("SELECT * FROM public.listar_tipos_donacion(?, ?) ORDER BY codigo",
            s.usuario, incluirInactivos, mapear = ::tipo)
    }

    suspend fun crearTipo(s: SesionNotificaciones, codigo: String, nombre: String, unidad: UnidadDonacion) =
        cambiarTipo(s, "SELECT (m.tipo).*, m.aplicado FROM public.crear_tipo_donacion(?, ?, ?, ?) m", codigo, nombre, unidad.name)

    suspend fun editarTipo(s: SesionNotificaciones, id: Long, revision: Long, nombre: String, unidad: UnidadDonacion) =
        cambiarTipo(s, "SELECT (m.tipo).*, m.aplicado FROM public.editar_tipo_donacion(?, ?, ?, ?, ?) m",
            id, revision, nombre, unidad.name)

    suspend fun desactivarTipo(s: SesionNotificaciones, id: Long, revision: Long) =
        cambiarTipo(s, "SELECT (m.tipo).*, m.aplicado FROM public.desactivar_tipo_donacion(?, ?, ?) m", id, revision)

    private suspend fun cambiarTipo(s: SesionNotificaciones, sql: String, vararg datos: Any) =
        transaccion(s, Role.ADMINISTRADOR, escritura = true) { c ->
            c.consultar007(sql, s.usuario, *datos) { CambioTipoDonacionDto(tipo(it), it.getBoolean("aplicado")) }.single()
        }

    suspend fun registrar(s: SesionNotificaciones, rol: Role, ciudadano: Long, datos: AltaDonacionRequest,
                          cantidad: BigDecimal, clave: UUID) =
        transaccion(s, rol, escritura = true, verificarDespues = true) { c ->
            // registrar_donacion adquiere SHARE sobre actor y titular en orden por ID.
            c.consultar007("""
                SELECT (m.donacion).*, m.aplicado FROM public.registrar_donacion(?, ?, ?, ?, ?, ?, ?, ?) m
                """.trimIndent(), s.usuario, ciudadano, datos.idTipoDonacion, datos.idCentro, datos.idCampana,
                datos.descripcion, cantidad, clave) { CambioDonacionDto(donacion(it, rol), it.getBoolean("aplicado")) }.single()
        }

    suspend fun detalle(s: SesionNotificaciones, rol: Role, id: Long) = transaccion(s, rol) { c ->
        c.consultar007("SELECT * FROM public.obtener_donacion(?, ?)", s.usuario, id) { donacion(it, rol) }.single()
    }

    suspend fun listar(s: SesionNotificaciones, rol: Role, f: FiltrosDonacion) = transaccion(s, rol) { c ->
        c.consultar007("""
            SELECT * FROM public.listar_donaciones(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ORDER BY fecha_registro DESC, id_donacion DESC
            """.trimIndent(), s.usuario, f.estado?.name, f.centro, f.tipo, f.campana, f.desde, f.hasta,
            f.antesDeFecha, f.antesDeId, f.limite) { donacion(it, rol) }
    }

    suspend fun resolver(s: SesionNotificaciones, id: Long, operacion: ResolucionDonacion, motivo: String? = null) =
        transaccion(s, operacion.rol, escritura = true) { c ->
            val argumentos = if (operacion == ResolucionDonacion.CONFIRMAR) arrayOf<Any?>(s.usuario, id)
                else arrayOf<Any?>(s.usuario, id, motivo)
            val parametros = if (operacion == ResolucionDonacion.CONFIRMAR) "?, ?" else "?, ?, ?"
            val (cambio, aviso) = c.consultar007("""
                SELECT (m.donacion).*, m.aplicado, m.tipo_notificacion, m.clave_evento, m.fecha_evento
                FROM public.${operacion.funcion}($parametros) m
                """.trimIndent(), *argumentos) { r ->
                val resultado = CambioDonacionDto(donacion(r, operacion.rol), r.getBoolean("aplicado"))
                val aviso = r.getString("tipo_notificacion")?.takeIf { resultado.aplicado }?.let {
                    check(it == operacion.evento?.name)
                    AvisoDonacion(requireNotNull(operacion.evento), r.getString("clave_evento"),
                        requireNotNull(r.getObject("fecha_evento", OffsetDateTime::class.java)))
                }
                resultado to aviso
            }.single()

            // NULL en una resolución aplicada ya es la decisión de SQL bajo lock del titular.
            if (aviso != null) {
                try {
                    c.persistirEvento007(cambio.donacion.idCiudadano, aviso.tipo, cambio.donacion.idDonacion,
                        aviso.clave, aviso.fecha)
                } catch (e: SQLException) {
                    if (e.sqlState in estadosTransitorios) throw e
                    throw FalloAvisoDonacion(e.sqlState)
                }
            }
            cambio
        }

    private suspend fun <T> transaccion(
        s: SesionNotificaciones, rol: Role, escritura: Boolean = false, verificarDespues: Boolean = false,
        operacion: (Connection) -> T
    ): T {
        val contexto = currentCoroutineContext()
        for (intento in 1..3) {
            try {
                return conexion007(conectar) { c ->
                    try {
                        c.transaccion007 {
                            contexto.ensureActive()
                            if (!verificarDespues) c.verificarSesion007(s, rol)
                            operacion(c).also {
                                if (verificarDespues) c.verificarSesion007(s, rol)
                                contexto.ensureActive()
                            }
                        }
                    } catch (e: SQLException) {
                        throw e.comoConflictoDonacion()
                    }
                }
            } catch (e: SQLException) {
                if (!escritura || intento == 3 || e.sqlState !in estadosTransitorios) throw e
                // Reabrir la transacción completa con los argumentos y UUID originales.
                delay(25L * intento)
            }
        }
        error("Reintentos agotados")
    }
}

private data class AvisoDonacion(val tipo: TipoNotificacion, val clave: String, val fecha: OffsetDateTime)

private fun SQLException.comoConflictoDonacion(): Exception {
    val mensaje = when (sqlState) {
        "P1001" -> "Campaña o centro no elegible"
        "P1002" -> "La clave de registro ya se usó con otros datos o registrador"
        "P1003" -> "La donación ya fue resuelta"
        "P1004" -> "Tipo de donación o centro no disponible"
        "P1005" -> "El historial no admite el cambio"
        "P1006" -> "La revisión del tipo de donación cambió"
        else -> return this
    }
    val detalle = (this as? PSQLException)?.serverErrorMessage?.detail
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
