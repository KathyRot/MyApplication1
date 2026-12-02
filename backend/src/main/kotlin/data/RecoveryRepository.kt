
package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.notifications.notificarPassword007
import com.ecosuma.security.RecoverySecurityService
import com.ecosuma.security.PasswordService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.Connection
import java.time.OffsetDateTime

data class SolicitudRecuperacionCreada(
    val id: Long,
    val correo: String,
    val codigo: String
)

class RecoveryRepository {

    private val seguridad = RecoverySecurityService

    // EJECUTAR OPERACIONES MEDIANTE TRANSACCIONES

    private suspend fun <T> transaccion(
        operacion: (Connection) -> T
    ): T = withContext(Dispatchers.IO) {

        DatabaseFactory.getConnection().use { connection ->

            connection.autoCommit = false

            try {

                val resultado = operacion(connection)

                connection.commit()

                resultado

            } catch (error: Throwable) {

                try {
                    connection.rollback()
                } catch (rollbackError: Exception) {
                    error.addSuppressed(rollbackError)
                }

                throw error
            }
        }
    }

    // BUSCAR Y BLOQUEAR USUARIO ACTIVO

    private fun bloquearUsuarioPorCorreo(
        connection: Connection,
        correo: String
    ): Pair<Long, String>? {

        val sql = """
            SELECT id_usuario, correo
            FROM public.usuarios
            WHERE LOWER(correo) = LOWER(?)
              AND activo = TRUE
              AND rol = 'CIUDADANO'
            FOR UPDATE
        """.trimIndent()

        return connection.prepareStatement(sql).use { statement ->

            statement.setString(1, correo.trim())

            statement.executeQuery().use { rs ->

                if (rs.next()) {

                    Pair(
                        rs.getLong("id_usuario"),
                        rs.getString("correo")
                    )

                } else {
                    null
                }
            }
        }
    }

    // BLOQUEAR USUARIO MEDIANTE IDENTIFICADOR

    private fun bloquearUsuarioPorId(
        connection: Connection,
        usuarioId: Long
    ): Boolean {

        val sql = """
            SELECT id_usuario
            FROM public.usuarios
            WHERE id_usuario = ?
              AND activo = TRUE
              AND rol = 'CIUDADANO'
            FOR UPDATE
        """.trimIndent()

        return connection.prepareStatement(sql).use { statement ->

            statement.setLong(1, usuarioId)

            statement.executeQuery().use { rs ->
                rs.next()
            }
        }
    }

    // CREAR SOLICITUD DE RECUPERACION

    suspend fun crearSolicitud(
        correo: String
    ): SolicitudRecuperacionCreada? = transaccion { connection ->

        val usuario = bloquearUsuarioPorCorreo(
            connection,
            correo
        ) ?: return@transaccion null

        val usuarioId = usuario.first
        val correoReal = usuario.second

        val ahora = seguridad.ahora()

        // CONSULTAR ULTIMA SOLICITUD

        val ultimaSolicitudSql = """
            SELECT fecha_creacion
            FROM public.recuperacion_password
            WHERE id_usuario = ?
            ORDER BY fecha_creacion DESC,
                     id_recuperacion DESC
            LIMIT 1
        """.trimIndent()

        val ultimaSolicitud = connection
            .prepareStatement(ultimaSolicitudSql)
            .use { statement ->

                statement.setLong(1, usuarioId)

                statement.executeQuery().use { rs ->

                    if (rs.next()) {

                        rs.getObject(
                            "fecha_creacion",
                            OffsetDateTime::class.java
                        )

                    } else {
                        null
                    }
                }
            }

        // CONTROLAR INTERVALO DE REENVIO

        if (ultimaSolicitud != null &&
            ahora.isBefore(
                ultimaSolicitud.plusSeconds(
                    seguridad.REENVIO_SEGUNDOS
                )
            )
        ) {
            return@transaccion null
        }

        // LIMITAR SOLICITUDES POR HORA

        val limiteSql = """
            SELECT COUNT(*)
            FROM public.recuperacion_password
            WHERE id_usuario = ?
              AND fecha_creacion >= ?
        """.trimIndent()

        val solicitudesRecientes = connection
            .prepareStatement(limiteSql)
            .use { statement ->

                statement.setLong(1, usuarioId)

                statement.setObject(
                    2,
                    ahora.minusHours(1)
                )

                statement.executeQuery().use { rs ->

                    rs.next()

                    rs.getLong(1)
                }
            }

        if (solicitudesRecientes >= 5) {
            return@transaccion null
        }

        // INVALIDAR SOLICITUDES ANTERIORES

        invalidarSolicitudesAbiertas(
            connection,
            usuarioId
        )

        // GENERAR CODIGO Y HASH

        val codigo = seguridad.generarCodigo()

        val codigoHash = seguridad.hashCodigo(
            usuarioId,
            codigo
        )

        val expiracion = seguridad.expiracionCodigo(
            ahora
        )

        // GUARDAR SOLICITUD

        val insertarSql = """
            INSERT INTO public.recuperacion_password (
                id_usuario,
                codigo_hash,
                fecha_creacion,
                fecha_expiracion,
                intentos,
                utilizado,
                invalidado
            )
            VALUES (?, ?, ?, ?, 0, FALSE, FALSE)
            RETURNING id_recuperacion
        """.trimIndent()

        val solicitudId = connection
            .prepareStatement(insertarSql)
            .use { statement ->

                statement.setLong(1, usuarioId)

                statement.setString(2, codigoHash)

                statement.setObject(3, ahora)

                statement.setObject(4, expiracion)

                statement.executeQuery().use { rs ->

                    check(rs.next()) {
                        "No se pudo crear la solicitud"
                    }

                    rs.getLong("id_recuperacion")
                }
            }

        SolicitudRecuperacionCreada(
            id = solicitudId,
            correo = correoReal,
            codigo = codigo
        )
    }

    // INVALIDAR SOLICITUDES ABIERTAS

    private fun invalidarSolicitudesAbiertas(
        connection: Connection,
        usuarioId: Long
    ) {

        val sql = """
            UPDATE public.recuperacion_password
            SET invalidado = TRUE
            WHERE id_usuario = ?
              AND utilizado = FALSE
              AND invalidado = FALSE
        """.trimIndent()

        connection.prepareStatement(sql).use { statement ->

            statement.setLong(1, usuarioId)

            statement.executeUpdate()
        }
    }

    // INVALIDAR UNA SOLICITUD ESPECIFICA

    private fun invalidarSolicitud(
        connection: Connection,
        solicitudId: Long
    ) {

        val sql = """
            UPDATE public.recuperacion_password
            SET invalidado = TRUE
            WHERE id_recuperacion = ?
              AND utilizado = FALSE
              AND invalidado = FALSE
        """.trimIndent()

        connection.prepareStatement(sql).use { statement ->

            statement.setLong(1, solicitudId)

            statement.executeUpdate()
        }
    }

    // INVALIDAR SI FALLA EL ENVIO DEL CORREO

    suspend fun invalidarPorErrorCorreo(
        solicitudId: Long
    ): Unit = transaccion { connection ->

        invalidarSolicitud(
            connection,
            solicitudId
        )
    }

    // VERIFICAR CODIGO DE RECUPERACION

    suspend fun verificarCodigo(
        correo: String,
        codigo: String
    ): String? = transaccion { connection ->

        if (!seguridad.codigoValido(codigo)) {
            return@transaccion null
        }

        val usuario = bloquearUsuarioPorCorreo(
            connection,
            correo
        ) ?: return@transaccion null

        val usuarioId = usuario.first

        val sql = """
            SELECT
                id_recuperacion,
                codigo_hash,
                fecha_expiracion,
                intentos,
                fecha_verificacion
            FROM public.recuperacion_password
            WHERE id_usuario = ?
              AND utilizado = FALSE
              AND invalidado = FALSE
            FOR UPDATE
        """.trimIndent()

        connection.prepareStatement(sql).use { statement ->

            statement.setLong(1, usuarioId)

            statement.executeQuery().use { rs ->

                if (!rs.next()) {
                    return@transaccion null
                }

                val solicitudId =
                    rs.getLong("id_recuperacion")

                val codigoHash =
                    rs.getString("codigo_hash")

                val expiracion = rs.getObject(
                    "fecha_expiracion",
                    OffsetDateTime::class.java
                )

                val intentos =
                    rs.getInt("intentos")

                val fechaVerificacion = rs.getObject(
                    "fecha_verificacion",
                    OffsetDateTime::class.java
                )

                // IMPEDIR VERIFICACIONES REPETIDAS

                if (fechaVerificacion != null) {
                    return@transaccion null
                }

                val ahora = seguridad.ahora()

                // VALIDAR EXPIRACION E INTENTOS

                if (!ahora.isBefore(expiracion) ||
                    seguridad.intentosAgotados(intentos)
                ) {

                    invalidarSolicitud(
                        connection,
                        solicitudId
                    )

                    return@transaccion null
                }

                // COMPROBAR CODIGO

                val correcto = seguridad.verificarCodigo(
                    usuarioId,
                    codigo,
                    codigoHash
                )

                if (!correcto) {

                    registrarIntentoFallido(
                        connection,
                        solicitudId,
                        intentos + 1
                    )

                    return@transaccion null
                }

                // GENERAR TOKEN DE RESTABLECIMIENTO

                val token = seguridad.generarToken()

                val tokenHash = seguridad.hashToken(
                    token
                )

                val tokenExpiracion =
                    seguridad.expiracionToken(ahora)

                val actualizarSql = """
                    UPDATE public.recuperacion_password
                    SET fecha_verificacion = ?,
                        token_restablecimiento_hash = ?,
                        token_expiracion = ?
                    WHERE id_recuperacion = ?
                      AND utilizado = FALSE
                      AND invalidado = FALSE
                      AND fecha_verificacion IS NULL
                """.trimIndent()

                val actualizado = connection
                    .prepareStatement(actualizarSql)
                    .use { actualizar ->

                        actualizar.setObject(1, ahora)

                        actualizar.setString(2, tokenHash)

                        actualizar.setObject(
                            3,
                            tokenExpiracion
                        )

                        actualizar.setLong(
                            4,
                            solicitudId
                        )

                        actualizar.executeUpdate() == 1
                    }

                if (!actualizado) {
                    return@transaccion null
                }

                token
            }
        }
    }

    // REGISTRAR INTENTO INCORRECTO

    private fun registrarIntentoFallido(
        connection: Connection,
        solicitudId: Long,
        intentos: Int
    ) {

        val sql = """
            UPDATE public.recuperacion_password
            SET intentos = ?,
                invalidado = ?
            WHERE id_recuperacion = ?
              AND utilizado = FALSE
              AND invalidado = FALSE
        """.trimIndent()

        connection.prepareStatement(sql).use { statement ->

            statement.setInt(1, intentos)

            statement.setBoolean(
                2,
                seguridad.intentosAgotados(intentos)
            )

            statement.setLong(3, solicitudId)

            statement.executeUpdate()
        }
    }

    // RESTABLECER CONTRASENA

    suspend fun restablecerPassword(
        token: String,
        nuevaPassword: String
    ): Boolean {

        if (!seguridad.tokenValido(token) ||
            !PasswordService.isValidPassword(nuevaPassword)
        ) {
            return false
        }

        val tokenHash = seguridad.hashToken(token)

        // LOCALIZAR USUARIO ASOCIADO AL TOKEN

        return transaccion { connection ->

            val buscarUsuarioSql = """
                SELECT id_usuario
                FROM public.recuperacion_password
                WHERE token_restablecimiento_hash = ?
                  AND utilizado = FALSE
                  AND invalidado = FALSE
                  AND fecha_verificacion IS NOT NULL
                  AND token_expiracion > CURRENT_TIMESTAMP
            """.trimIndent()

            val usuarioId = connection
                .prepareStatement(buscarUsuarioSql)
                .use { statement ->

                    statement.setString(1, tokenHash)

                    statement.executeQuery().use { rs ->

                        if (rs.next()) {
                            rs.getLong("id_usuario")
                        } else {
                            null
                        }
                    }
                } ?: return@transaccion false

            // BLOQUEAR USUARIO ANTES DE LA SOLICITUD

            if (!bloquearUsuarioPorId(
                    connection,
                    usuarioId
                )
            ) {
                return@transaccion false
            }

            // VOLVER A VALIDAR TOKEN BAJO BLOQUEO

            val buscarSolicitudSql = """
                SELECT
                    id_recuperacion,
                    token_expiracion
                FROM public.recuperacion_password
                WHERE id_usuario = ?
                  AND token_restablecimiento_hash = ?
                  AND utilizado = FALSE
                  AND invalidado = FALSE
                  AND fecha_verificacion IS NOT NULL
                FOR UPDATE
            """.trimIndent()

            val solicitudId = connection
                .prepareStatement(buscarSolicitudSql)
                .use { statement ->

                    statement.setLong(1, usuarioId)

                    statement.setString(2, tokenHash)

                    statement.executeQuery().use { rs ->

                        if (!rs.next()) {
                            return@transaccion false
                        }

                        val expiracion = rs.getObject(
                            "token_expiracion",
                            OffsetDateTime::class.java
                        )

                        if (seguridad.estaExpirado(expiracion)) {

                            invalidarSolicitud(
                                connection,
                                rs.getLong("id_recuperacion")
                            )

                            return@transaccion false
                        }

                        rs.getLong("id_recuperacion")
                    }
                }

            // PROTEGER NUEVA CONTRASENA

            val nuevoHash = PasswordService.hash(
                nuevaPassword
            )

            // ACTUALIZAR CONTRASENA DEL USUARIO

            val actualizarUsuarioSql = """
                UPDATE public.usuarios
                SET password_hash = ?
                WHERE id_usuario = ?
                  AND activo = TRUE
                  AND rol = 'CIUDADANO'
            """.trimIndent()

            val usuarioActualizado = connection
                .prepareStatement(actualizarUsuarioSql)
                .use { statement ->

                    statement.setString(1, nuevoHash)

                    statement.setLong(2, usuarioId)

                    statement.executeUpdate() == 1
                }

            check(usuarioActualizado) {
                "No se pudo actualizar la contrasena"
            }

            // CONSUMIR TOKEN DE USO UNICO

            val consumirSql = """
                UPDATE public.recuperacion_password
                SET utilizado = TRUE
                WHERE id_recuperacion = ?
                  AND utilizado = FALSE
                  AND invalidado = FALSE
                  AND token_expiracion > clock_timestamp()
            """.trimIndent()

            val consumido = connection
                .prepareStatement(consumirSql)
                .use { statement ->

                    statement.setLong(1, solicitudId)

                    statement.executeUpdate() == 1
                }

            check(consumido) {
                "No se pudo consumir el token"
            }

            // INVALIDAR OTRAS SOLICITUDES

            invalidarSolicitudesAbiertas(
                connection,
                usuarioId
            )

            connection.notificarPassword007(usuarioId)
            true
        }
    }
}
