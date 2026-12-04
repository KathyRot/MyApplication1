package com.ecosuma.notifications

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.models.Role
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

internal fun notificacionesHabilitadas() =
    System.getenv("ECOSUMA_NOTIFICATIONS_ENABLED") == "true"

internal data class SesionNotificaciones(val usuario: Long, val version: Long)

@Serializable
class InstalacionRequest(
    val idInstalacion: String,
    val credencial: String,
    val tokenFcm: String,
    val idDispositivoEsperado: Long? = null,
    val versionVinculacionEsperada: Long? = null,
    val reasignar: Boolean = false
)

@Serializable
internal class RotacionRequest(val credencial: String, val versionVinculacion: Long, val tokenFcm: String)

@Serializable
internal class BajaDispositivoRequest(val credencial: String, val versionVinculacion: Long)

@Serializable
data class VinculacionDto(
    val idDispositivo: Long,
    val versionVinculacion: Long,
    val primerInicio: Boolean = false
)

@Serializable
internal data class NotificacionDto(
    val idNotificacion: Long,
    val idPublico: String,
    val tipo: String,
    val titulo: String,
    val mensaje: String,
    val moduloDestino: String,
    val idReferencia: Long?,
    val fechaCreacion: String,
    val fechaLectura: String?
)

@Serializable
internal data class AnuncioDto(
    val idAnuncio: Long,
    val titulo: String,
    val mensaje: String,
    val ubicacion: String?,
    val cancelado: Boolean,
    val prioridad: Int,
    val fechaInicio: String,
    val fechaFin: String?,
    val requiereConfirmacion: Boolean,
    val versionConfirmacion: Long,
    val fechaConfirmacion: String?
)

internal data class DatosAnuncio(
    val titulo: String, val mensaje: String, val ubicacion: String?, val inicio: OffsetDateTime,
    val fin: OffsetDateTime?, val prioridad: Int, val requiereConfirmacion: Boolean
)

@Serializable
internal data class AnuncioAdminDto(
    val idAnuncio: Long, val titulo: String, val mensaje: String, val ubicacion: String?,
    val activo: Boolean, val cancelado: Boolean, val prioridad: Int, val fechaInicio: String,
    val fechaFin: String?, val requiereConfirmacion: Boolean, val versionConfirmacion: Long,
    val revision: Long, val fechaPublicacion: String?
)

internal class Solicitud007Invalida : IllegalArgumentException()

internal fun validar007(condicion: Boolean) {
    if (!condicion) throw Solicitud007Invalida()
}

internal fun uuid007(valor: String): UUID {
    val uuid = try { UUID.fromString(valor) } catch (_: IllegalArgumentException) { throw Solicitud007Invalida() }
    validar007(uuid.toString().equals(valor, ignoreCase = true))
    return uuid
}

private fun credencial007(valor: String): ByteArray {
    validar007(valor.length in 43..44)
    val bytes = try { Base64.getUrlDecoder().decode(valor) }
    catch (_: IllegalArgumentException) { throw Solicitud007Invalida() }
    if (bytes.size != 32) {
        bytes.fill(0)
        throw Solicitud007Invalida()
    }
    return bytes
}

private fun validarToken(token: String) =
    validar007(token.isNotBlank() && token.length <= 1024 &&
        token.toByteArray(Charsets.UTF_8).size <= 1024 && token.none { it.isWhitespace() || it.isISOControl() })

internal fun <T> Connection.consultar007(
    sql: String, vararg args: Any?, mapear: (ResultSet) -> T
): List<T> = prepareStatement(sql).use { statement ->
    args.forEachIndexed { i, valor ->
        if (valor is ByteArray) statement.setBytes(i + 1, valor)
        else statement.setObject(i + 1, valor)
    }
    statement.executeQuery().use { filas ->
        buildList { while (filas.next()) add(mapear(filas)) }
    }
}

internal suspend fun <T> conexion007(
    conectar: () -> Connection = DatabaseFactory::getConnection,
    operacion: (Connection) -> T
): T = withContext(Dispatchers.IO) {
    try {
        conectar().use(operacion)
    } catch (e: SQLException) {
        // Los detalles del servidor pueden contener parámetros JDBC.
        throw SQLException("Error PostgreSQL 007", e.sqlState)
    }
}

internal fun Connection.verificarSesion007(sesion: SesionNotificaciones, rol: Role) {
    val vigente = consultar007("""
        SELECT version_token FROM public.usuarios
        WHERE id_usuario = ? AND activo AND rol = ? FOR SHARE
        """.trimIndent(), sesion.usuario, rol.name) { it.getLong(1) }.singleOrNull()
    if (vigente != sesion.version) throw SQLException("Sesión obsoleta", "P0701")
}

internal class NotificationRepository(
    private val conectar: () -> Connection = DatabaseFactory::getConnection
) {
    suspend fun registrar(sesion: SesionNotificaciones, datos: InstalacionRequest, login: Boolean): VinculacionDto {
        val uuid = uuid007(datos.idInstalacion)
        validarToken(datos.tokenFcm)
        val id = datos.idDispositivoEsperado
        val version = datos.versionVinculacionEsperada
        validar007(login || !datos.reasignar)
        validar007((id == null && version == null) ||
            (login && id != null && id > 0 && version != null && version > 0))
        val credencial = credencial007(datos.credencial)
        try {
            return conexion007(conectar) { c ->
                if (login && (datos.reasignar || id != null)) {
                    c.consultar007("SELECT * FROM ecosuma_operacion.reasignar_instalacion_usuario(?, ?, ?, ?, ?, ?, ?)",
                        sesion.usuario, uuid, credencial, datos.tokenFcm, sesion.version, id, version, mapear = ::vinculo)
                } else {
                    c.consultar007("SELECT * FROM ecosuma_operacion.registrar_dispositivo_usuario(?, ?, ?, ?, ?, ?)",
                        sesion.usuario, uuid, credencial, datos.tokenFcm, sesion.version, login, mapear = ::vinculo)
                }.single()
            }
        } finally {
            credencial.fill(0)
        }
    }

    suspend fun rotar(sesion: SesionNotificaciones, id: Long, datos: RotacionRequest): VinculacionDto {
        validar007(id > 0 && datos.versionVinculacion > 0)
        validarToken(datos.tokenFcm)
        val credencial = credencial007(datos.credencial)
        try {
            return conexion007(conectar) { c ->
                c.consultar007("SELECT * FROM public.rotar_token_dispositivo(?, ?, ?, ?, ?, ?)",
                    sesion.usuario, id, datos.versionVinculacion, sesion.version, credencial, datos.tokenFcm) {
                    VinculacionDto(it.getLong("id_dispositivo"), it.getLong("version_vinculacion"))
                }.single()
            }
        } finally {
            credencial.fill(0)
        }
    }

    suspend fun desvincular(sesion: SesionNotificaciones, id: Long, datos: BajaDispositivoRequest): Boolean {
        validar007(id > 0 && datos.versionVinculacion > 0)
        val credencial = credencial007(datos.credencial)
        try {
            return conexion007(conectar) { c ->
                c.consultar007("SELECT public.desvincular_dispositivo_usuario(?, ?, ?, ?, ?)",
                    sesion.usuario, id, datos.versionVinculacion, sesion.version, credencial) {
                    it.getBoolean(1)
                }.single()
            }
        } finally {
            credencial.fill(0)
        }
    }

    // La 007 verifica el actor. Mantener el bloqueo de su sesión hasta terminar la consulta.
    private suspend fun <T> conSesion(
        sesion: SesionNotificaciones, rol: Role = Role.CIUDADANO, operacion: (Connection) -> T
    ): T =
        conexion007(conectar) { c ->
            c.transaccion007 {
                c.verificarSesion007(sesion, rol)
                operacion(c)
            }
        }

    suspend fun listar(s: SesionNotificaciones, noLeidas: Boolean, fecha: OffsetDateTime?, id: Long?, limite: Int) =
        conSesion(s) { c ->
            c.consultar007("SELECT * FROM public.listar_notificaciones(?, ?, ?, ?, ?)",
                s.usuario, noLeidas, fecha, id, limite, mapear = ::notificacion)
        }

    suspend fun detalle(s: SesionNotificaciones, id: UUID) = conSesion(s) { c ->
        c.consultar007("SELECT * FROM public.obtener_notificacion(?, ?)", s.usuario, id, mapear = ::notificacion).single()
    }

    suspend fun contar(s: SesionNotificaciones) = conSesion(s) { c ->
        c.consultar007("SELECT public.contar_notificaciones_no_leidas(?)", s.usuario) { it.getLong(1) }.single()
    }

    suspend fun leer(s: SesionNotificaciones, id: UUID) = conSesion(s) { c ->
        c.consultar007("SELECT public.marcar_notificacion_leida(?, ?)", s.usuario, id) {
            it.getObject(1, OffsetDateTime::class.java).toString()
        }.single()
    }

    suspend fun anuncios(s: SesionNotificaciones, confirmados: Boolean, prioridad: Int?,
                         fecha: OffsetDateTime?, id: Long?, limite: Int) = conSesion(s) { c ->
        c.consultar007("SELECT * FROM public.listar_anuncios_destacados(?, ?, ?, ?, ?, ?)",
            s.usuario, confirmados, prioridad, fecha, id, limite) {
            AnuncioDto(it.getLong("id_anuncio"), it.getString("titulo"), it.getString("mensaje"),
                it.getString("ubicacion"), it.getBoolean("cancelado"), it.getInt("prioridad"),
                requireNotNull(it.fecha("fecha_inicio")), it.fecha("fecha_fin"), it.getBoolean("requiere_confirmacion"),
                it.getLong("version_confirmacion"), it.fecha("fecha_confirmacion"))
        }
    }

    suspend fun confirmar(s: SesionNotificaciones, id: Long, version: Long) = conSesion(s) { c ->
        c.consultar007("SELECT public.confirmar_anuncio_destacado(?, ?, ?)", s.usuario, id, version) {
            it.getObject(1, OffsetDateTime::class.java).toString()
        }.single()
    }

    suspend fun listarAnunciosAdmin(s: SesionNotificaciones, activo: Boolean?, antesDeId: Long?, limite: Int) =
        conSesion(s, Role.ADMINISTRADOR) { c ->
            c.consultar007("""
                SELECT id_anuncio, titulo, mensaje, ubicacion, activo, cancelado, prioridad, fecha_inicio,
                       fecha_fin, requiere_confirmacion, version_confirmacion, revision, fecha_publicacion
                FROM public.anuncios_destacados
                WHERE (CAST(? AS boolean) IS NULL OR activo = ?)
                  AND (CAST(? AS bigint) IS NULL OR id_anuncio < ?)
                ORDER BY id_anuncio DESC
                LIMIT ?
                """.trimIndent(), activo, activo, antesDeId, antesDeId, limite, mapear = ::anuncioAdmin)
        }

    suspend fun detalleAnuncioAdmin(s: SesionNotificaciones, id: Long) = conSesion(s, Role.ADMINISTRADOR) { c ->
        c.consultar007("""
            SELECT id_anuncio, titulo, mensaje, ubicacion, activo, cancelado, prioridad, fecha_inicio,
                   fecha_fin, requiere_confirmacion, version_confirmacion, revision, fecha_publicacion
            FROM public.anuncios_destacados WHERE id_anuncio = ?
            """.trimIndent(), id, mapear = ::anuncioAdmin).singleOrNull()
            ?: throw SQLException("Anuncio inexistente", "P0002")
    }

    suspend fun crearAnuncio(s: SesionNotificaciones, datos: DatosAnuncio) =
        conSesion(s, Role.ADMINISTRADOR) { c ->
            c.consultar007("SELECT * FROM public.crear_anuncio_destacado(?, ?, ?, ?, ?, ?, ?, ?)",
                s.usuario, datos.titulo, datos.mensaje, datos.ubicacion, datos.inicio,
                datos.fin, datos.prioridad, datos.requiereConfirmacion, mapear = ::anuncioAdmin).single()
        }

    suspend fun editarAnuncio(s: SesionNotificaciones, id: Long, revision: Long, datos: DatosAnuncio,
                              cancelado: Boolean, esencial: Boolean) = conSesion(s, Role.ADMINISTRADOR) { c ->
        c.consultar007("SELECT * FROM public.editar_anuncio_destacado(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            s.usuario, id, revision, datos.titulo, datos.mensaje, datos.ubicacion, datos.inicio,
            datos.fin, datos.prioridad, datos.requiereConfirmacion, cancelado, esencial,
            mapear = ::anuncioAdmin).single()
    }

    suspend fun publicarAnuncio(s: SesionNotificaciones, id: Long, publicar: Boolean) =
        conSesion(s, Role.ADMINISTRADOR) { c ->
            val sql = if (publicar) "SELECT * FROM public.publicar_anuncio_destacado(?, ?)"
                else "SELECT * FROM public.desactivar_anuncio_destacado(?, ?)"
            c.consultar007(sql, s.usuario, id, mapear = ::anuncioAdmin).single()
        }

    private fun anuncioAdmin(r: ResultSet) = AnuncioAdminDto(
        r.getLong("id_anuncio"), r.getString("titulo"), r.getString("mensaje"), r.getString("ubicacion"),
        r.getBoolean("activo"), r.getBoolean("cancelado"), r.getInt("prioridad"),
        requireNotNull(r.fecha("fecha_inicio")), r.fecha("fecha_fin"), r.getBoolean("requiere_confirmacion"),
        r.getLong("version_confirmacion"), r.getLong("revision"), r.fecha("fecha_publicacion")
    )

    private fun vinculo(r: ResultSet) =
        VinculacionDto(r.getLong("id_dispositivo"), r.getLong("version_vinculacion"), r.getBoolean("primer_inicio"))

    private fun notificacion(r: ResultSet) = NotificacionDto(
        r.getLong("id_notificacion"), r.getString("id_publico"), r.getString("tipo"),
        r.getString("titulo"), r.getString("mensaje"), r.getString("modulo_destino"),
        r.getLong("id_referencia").let { if (r.wasNull()) null else it },
        requireNotNull(r.fecha("fecha_creacion")), r.fecha("fecha_lectura")
    )

    private fun ResultSet.fecha(columna: String) = getObject(columna, OffsetDateTime::class.java)?.toString()
}
