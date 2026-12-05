package com.ecosuma.notifications

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.models.Role
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun <T> Connection.transaccion007(operacion: () -> T): T {
    autoCommit = false
    try {
        return operacion().also { commit() }
    } catch (error: Throwable) {
        try {
            rollback()
        } catch (rollback: Exception) {
            error.addSuppressed(rollback)
        }
        throw error
    }
}

internal fun Connection.notificarEvento007(
    usuario: Long,
    tipo: TipoNotificacion,
    referencia: Long?,
    clave: String,
    fecha: OffsetDateTime,
    mensajePrivado: String? = null,
    habilitada: Boolean = notificacionesHabilitadas()
) {
    if (!habilitada) return
    val (rol, activo) = consultar007("""
        SELECT rol, activo FROM public.usuarios WHERE id_usuario = ? FOR SHARE
        """.trimIndent(), usuario) { it.getString("rol") to it.getBoolean("activo") }.singleOrNull()
        ?: throw SQLException("Titular de notificación inexistente", "P0002")
    if (rol != "CIUDADANO") throw SQLException("Titular de notificación con rol incompatible", "23514")
    if (!activo) return

    persistirEvento007(usuario, tipo, referencia, clave, fecha, mensajePrivado)
}

// Para productores cuyo contrato SQL ya comprobó y bloqueó el destinatario.
internal fun Connection.persistirEvento007(
    usuario: Long,
    tipo: TipoNotificacion,
    referencia: Long?,
    clave: String,
    fecha: OffsetDateTime,
    mensajePrivado: String? = null
) {
    val contenido = NotificationCatalog.crear(tipo, referencia, mensajePersonalizado = mensajePrivado)
    consultar007("SELECT public.crear_notificacion(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        usuario, tipo.name, contenido.titulo, contenido.mensaje, contenido.modulo, contenido.canal,
        referencia, clave, fecha, true) { Unit }.single()
}

internal fun Connection.notificarPassword007(usuario: Long) {
    if (!notificacionesHabilitadas()) return
    val (version, fecha) = consultar007("""
        SELECT version_token, clock_timestamp() FROM public.usuarios WHERE id_usuario = ?
        """.trimIndent(), usuario) {
        it.getLong(1) to it.getObject(2, OffsetDateTime::class.java)
    }.single()
    notificarEvento007(usuario, TipoNotificacion.PASSWORD_CHANGED, null,
        "PASSWORD_CHANGED:$usuario:$version", fecha)
}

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
