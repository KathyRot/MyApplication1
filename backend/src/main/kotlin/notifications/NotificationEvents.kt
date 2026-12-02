package com.ecosuma.notifications

import java.sql.Connection
import java.sql.SQLException
import java.time.OffsetDateTime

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
