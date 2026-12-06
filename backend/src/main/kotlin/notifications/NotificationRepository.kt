package com.ecosuma.notifications

import com.ecosuma.data.PostgresUserRepository
import com.ecosuma.data.filasOperacion
import com.ecosuma.data.operacion
import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.Role
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID
import java.util.TreeMap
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
internal data class PreferenciaNotificacionDto(val categoria: String, val habilitada: Boolean, val revision: Long)

@Serializable
internal data class LecturaMasivaDto(val fechaOperacion: String, val cantidadMarcadas: Long)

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

internal class NotificationRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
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
            return if (login && (datos.reasignar || id != null)) {
                jdbc.operacion("SELECT * FROM ecosuma_operacion.reasignar_instalacion_usuario(?, ?, ?, ?, ?, ?::bigint, ?::bigint)",
                    sesion.usuario, uuid, credencial, datos.tokenFcm, sesion.version, id, version, convertir = ::vinculo).single()
            } else {
                jdbc.operacion("SELECT * FROM ecosuma_operacion.registrar_dispositivo_usuario(?, ?, ?, ?, ?, ?)",
                    sesion.usuario, uuid, credencial, datos.tokenFcm, sesion.version, login, convertir = ::vinculo).single()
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
            return jdbc.operacion("SELECT * FROM ecosuma_operacion.rotar_token_dispositivo(?, ?, ?, ?, ?, ?)",
                sesion.usuario, id, datos.versionVinculacion, sesion.version, credencial, datos.tokenFcm) {
                VinculacionDto(it.getLong("id_dispositivo"), it.getLong("version_vinculacion"))
            }.single()
        } finally {
            credencial.fill(0)
        }
    }

    suspend fun desvincular(sesion: SesionNotificaciones, id: Long, datos: BajaDispositivoRequest): Boolean {
        validar007(id > 0 && datos.versionVinculacion > 0)
        val credencial = credencial007(datos.credencial)
        try {
            return jdbc.operacion("SELECT ecosuma_operacion.desvincular_dispositivo_usuario(?, ?, ?, ?, ?)",
                sesion.usuario, id, datos.versionVinculacion, sesion.version, credencial) { it.getBoolean(1) }.single()
        } finally {
            credencial.fill(0)
        }
    }

    suspend fun listar(s: SesionNotificaciones, noLeidas: Boolean, fecha: OffsetDateTime?, id: Long?, limite: Int) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_notificaciones(?, ?, ?::timestamptz, ?::bigint, ?, ?)",
            s.usuario, noLeidas, fecha, id, limite, s.version, convertir = ::notificacion)

    suspend fun detalle(s: SesionNotificaciones, id: UUID) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.obtener_notificacion(?, ?, ?)",
            s.usuario, id, s.version, convertir = ::notificacion).single()

    suspend fun contar(s: SesionNotificaciones) =
        jdbc.operacion("SELECT ecosuma_operacion.contar_notificaciones_no_leidas(?, ?)",
            s.usuario, s.version) { it.getLong(1) }.single()

    suspend fun leer(s: SesionNotificaciones, id: UUID) =
        jdbc.operacion("SELECT ecosuma_operacion.marcar_notificacion_leida(?, ?, ?)", s.usuario, id, s.version) {
            it.getObject(1, OffsetDateTime::class.java).toString()
        }.single()

    suspend fun preferencias(s: SesionNotificaciones): List<PreferenciaNotificacionDto> = operacionCiudadana(s) {
        jdbc.operacion("SELECT * FROM ecosuma_operacion.consultar_preferencias_notificaciones(?, ?)",
            s.usuario, s.version, convertir = ::preferencia)
    }

    suspend fun actualizarPreferencia(
        s: SesionNotificaciones, categoria: String, habilitada: Boolean, revisionEsperada: Long
    ): PreferenciaNotificacionDto = operacionCiudadana(s) {
        jdbc.operacion("SELECT * FROM ecosuma_operacion.actualizar_preferencia_notificacion(?, ?, ?, ?, ?)",
            s.usuario, s.version, categoria, habilitada, revisionEsperada,
            transaction = true, convertir = ::preferencia).single()
    }

    suspend fun leerTodas(s: SesionNotificaciones, idOperacion: UUID): LecturaMasivaDto = operacionCiudadana(s) {
        jdbc.operacion("SELECT * FROM ecosuma_operacion.marcar_notificaciones_leidas(?, ?, ?)",
            s.usuario, s.version, idOperacion, transaction = true) {
            LecturaMasivaDto(requireNotNull(it.fecha("fecha_operacion")), it.getLong("cantidad_marcadas"))
        }.single()
    }

    private suspend fun <T> operacionCiudadana(s: SesionNotificaciones, bloque: suspend () -> T): T = try {
        bloque()
    } catch (error: SQLException) {
        // Una sesión puede quedar obsoleta entre la autenticación HTTP y la llamada a la fachada.
        if (error.sqlState == "42501" &&
            !PostgresUserRepository(jdbc).verificarSesion(s.usuario, Role.CIUDADANO.name, s.version)) {
            throw SQLException("Sesión obsoleta", "P0701")
        }
        throw error
    }

    private fun preferencia(fila: ResultSet) = PreferenciaNotificacionDto(
        fila.getString("categoria"), fila.getBoolean("habilitada"), fila.getLong("revision")
    )

    suspend fun anuncios(s: SesionNotificaciones, confirmados: Boolean, prioridad: Int?,
                         fecha: OffsetDateTime?, id: Long?, limite: Int) =
        jdbc.operacion(
            "SELECT * FROM ecosuma_operacion.listar_anuncios_destacados(?, ?, ?::integer, ?::timestamptz, ?::bigint, ?, ?)",
            s.usuario, confirmados, prioridad, fecha, id, limite, s.version
        ) {
            AnuncioDto(it.getLong("id_anuncio"), it.getString("titulo"), it.getString("mensaje"),
                it.getString("ubicacion"), it.getBoolean("cancelado"), it.getInt("prioridad"),
                requireNotNull(it.fecha("fecha_inicio")), it.fecha("fecha_fin"), it.getBoolean("requiere_confirmacion"),
                it.getLong("version_confirmacion"), it.fecha("fecha_confirmacion"))
        }

    suspend fun confirmar(s: SesionNotificaciones, id: Long, version: Long) =
        jdbc.operacion("SELECT ecosuma_operacion.confirmar_anuncio_destacado(?, ?, ?, ?)",
            s.usuario, id, version, s.version) { it.getObject(1, OffsetDateTime::class.java).toString() }.single()

    suspend fun listarAnunciosAdmin(s: SesionNotificaciones, activo: Boolean?, antesDeId: Long?, limite: Int) =
        jdbc.run(JdbcPool.API, transaction = true) { conexion ->
            // La API HTTP usa ID descendente. La fachada pagina por (fecha_inicio, id_anuncio).
            conexion.transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ
            val seleccion = TreeMap<Long, AnuncioAdminDto>()
            var fecha: OffsetDateTime? = null
            var id: Long? = null
            val tamanoLote = 100
            do {
                val lote = conexion.filasOperacion(
                    "SELECT * FROM ecosuma_operacion.listar_anuncios_gestion(?, ?, ?::boolean, ?::timestamptz, ?::bigint, NULL::bigint, ?)",
                    s.usuario, s.version, activo, fecha, id, tamanoLote, convertir = ::anuncioAdmin
                )
                for (anuncio in lote) {
                    if (antesDeId == null || anuncio.idAnuncio < antesDeId) {
                        seleccion[anuncio.idAnuncio] = anuncio
                        if (seleccion.size > limite) seleccion.pollFirstEntry()
                    }
                }
                if (lote.size == tamanoLote) {
                    fecha = OffsetDateTime.parse(lote.last().fechaInicio)
                    id = lote.last().idAnuncio
                }
            } while (lote.size == tamanoLote)
            seleccion.descendingMap().values.toList()
        }

    suspend fun detalleAnuncioAdmin(s: SesionNotificaciones, id: Long) =
        jdbc.operacion(
            "SELECT * FROM ecosuma_operacion.listar_anuncios_gestion(?, ?, NULL::boolean, NULL::timestamptz, NULL::bigint, ?, 1)",
            s.usuario, s.version, id, convertir = ::anuncioAdmin
        ).singleOrNull() ?: throw SQLException("Anuncio inexistente", "P0002")

    suspend fun crearAnuncio(s: SesionNotificaciones, datos: DatosAnuncio) =
        jdbc.operacion(
            "SELECT * FROM ecosuma_operacion.crear_anuncio_destacado(?, ?, ?, ?::text, ?, ?::timestamptz, ?, ?, ?)",
            s.usuario, datos.titulo, datos.mensaje, datos.ubicacion, datos.inicio,
            datos.fin, datos.prioridad, datos.requiereConfirmacion, s.version, convertir = ::anuncioAdmin
        ).single()

    suspend fun editarAnuncio(s: SesionNotificaciones, id: Long, revision: Long, datos: DatosAnuncio,
                              cancelado: Boolean, esencial: Boolean) =
        jdbc.operacion(
            "SELECT * FROM ecosuma_operacion.editar_anuncio_destacado(?, ?, ?, ?, ?, ?::text, ?, ?::timestamptz, ?, ?, ?, ?, ?)",
            s.usuario, id, revision, datos.titulo, datos.mensaje, datos.ubicacion, datos.inicio,
            datos.fin, datos.prioridad, datos.requiereConfirmacion, cancelado, esencial, s.version, convertir = ::anuncioAdmin
        ).single()

    suspend fun publicarAnuncio(s: SesionNotificaciones, id: Long, publicar: Boolean): AnuncioAdminDto {
        val sql = if (publicar) "SELECT * FROM ecosuma_operacion.publicar_anuncio_destacado(?, ?, ?)"
            else "SELECT * FROM ecosuma_operacion.desactivar_anuncio_destacado(?, ?, ?)"
        return jdbc.operacion(sql, s.usuario, id, s.version, convertir = ::anuncioAdmin).single()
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
