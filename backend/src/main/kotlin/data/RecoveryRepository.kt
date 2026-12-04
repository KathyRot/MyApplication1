package com.ecosuma.data

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.database.fila
import com.ecosuma.security.PasswordService
import com.ecosuma.security.RecoverySecurityService
import java.sql.SQLException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class SolicitudRecuperacionCreada(
    val id: Long,
    val comprobante: UUID,
    val correo: String,
    val codigo: String
)

internal class RecoveryRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    private val seguridad = RecoverySecurityService

    suspend fun crearSolicitud(correo: String): SolicitudRecuperacionCreada? =
        jdbc.run(JdbcPool.CORREO, transaction = true) { connection ->
            val (titular, destinatario) = connection.fila(
                "SELECT * FROM ecosuma_correo.preparar_solicitud_correo(?)", correo
            ) { it.getLong("id_usuario") to it.getString("correo") } ?: return@run null
            val codigo = seguridad.generarCodigo()
            connection.fila("SELECT * FROM ecosuma_correo.crear_solicitud_correo(?, ?, ?)",
                correo, titular, seguridad.hashCodigo(titular, codigo)) {
                SolicitudRecuperacionCreada(
                    it.getLong("id_recuperacion"),
                    it.getObject("comprobante_envio", UUID::class.java),
                    destinatario,
                    codigo
                )
            }
        }

    suspend fun invalidarPorErrorCorreo(solicitud: SolicitudRecuperacionCreada) {
        jdbc.run(JdbcPool.CORREO) {
            it.fila("SELECT ecosuma_correo.invalidar_envio_fallido(?, ?)",
                solicitud.id, solicitud.comprobante) { row -> row.getBoolean(1) }
        }
    }

    suspend fun verificarCodigo(correo: String, codigo: String): String? {
        if (!seguridad.codigoValido(codigo)) return null
        return jdbc.run(JdbcPool.API, transaction = true) { connection ->
            val (titular, solicitud) = connection.fila(
                "SELECT * FROM ecosuma_api.preparar_verificacion_codigo(?)", correo
            ) { it.getLong("id_usuario") to it.getLong("id_recuperacion") } ?: return@run null

            val token = seguridad.generarToken()
            val valido = connection.fila("SELECT ecosuma_api.registrar_resultado_codigo(?, ?, ?, ?)",
                titular, solicitud, seguridad.hashCodigo(titular, codigo), seguridad.hashToken(token)
            ) { it.getBoolean(1) } == true
            // Un resultado falso también confirma los intentos e invalidaciones registrados por SQL.
            token.takeIf { valido }
        }
    }

    suspend fun restablecerPassword(token: String, nuevaPassword: String): Boolean {
        if (!seguridad.tokenValido(token) || !PasswordService.isValidPassword(nuevaPassword)) return false
        val hash = withContext(Dispatchers.Default) { PasswordService.hash(nuevaPassword) }
        return try {
            jdbc.run(JdbcPool.API) {
                it.fila("SELECT ecosuma_api.restablecer_password_por_token(?, ?)", seguridad.hashToken(token), hash) { row ->
                    row.getLong(1)
                    !row.wasNull()
                } == true
            }
        } catch (error: SQLException) {
            if (error.sqlState == "P1201") false else throw error
        }
    }
}
